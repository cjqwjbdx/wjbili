<div align="center">

# wjbili

面向 **Android 5.x / 512 MB RAM / 手表小方屏** 的哔哩终端魔改版

基于 [哔哩终端 BiliClient](https://gitee.com/RobinNotBad/BiliClient) `2.9.5-fix` / `develop`，
接入 [bilimiao2](https://github.com/10miaomiao/bilimiao2) 的**手机 B 站 API（appkey 身份体系）**

</div>

---

## 快速索引

- 设计基线（含架构、内存预算、第二轮清单）：`docs/DESIGN.md`
- 构建环境与命令：`docs/BUILD.md`
- 版本：简单版 `0.6.e · 最轻量版`（versionCode 15）/ 复杂版 `0.6.f · 全功能版`（versionCode 15）
- **可安装 APK**：
  - 最轻量版 `dist/wjbili-0.6.e-simple-release.apk`（2,867,181 B / 2.87 MB，**保留系统默认屏幕分辨率与「界面设置」手动调节、自带系统 MediaPlayer 轻量播放器（竖屏/横屏/自动旋转、0.5x–2.0x 倍速、细进度条）、无 ijk、无 .so**，默认内置播放，也可在设置切换凉腕 / 小电视外置播放器；包名 `com.RobinNotBad.BiliClient`）
  - 全功能版 `dist/wjbili-0.6.f-complex-release.apk`（5,977,947 B / 5.98 MB，**保留系统默认屏幕分辨率与「界面设置」手动调节**，含内置 ijk 播放器、直播/弹幕、动态、追番、创作中心、大会员等全部模块；包名 `com.RobinNotBad.BiliClient.complex`）
  - 两版均已签名（v1+v2 验签通过），可同时安装；V2 的简单版从 5.66 MB 压到 2.87 MB（−49.3%），完整方案见 `docs/DESIGN.md` §18–§21。

## 安装

```bash
adb install -r "./dist/wjbili-0.6.e-simple-release.apk"
adb install -r "./dist/wjbili-0.6.f-complex-release.apk"
```

构建产物也可直接在 `app/build/outputs/apk/release/app-release.apk` 取。
签名用的是 AGP 自带 debug keystore，仅供自用；分发请换成自己的密钥。

## 第二轮改动

第一轮完成数据层、登录、播放、抽奖接口与内存配置；第二轮完成物理裁剪、API 身份迁移、小屏 UI 与抽奖页面。

| 类别 | 内容 |
|---|---|
| 数据层 | 新增 `BiliAppSign`（appkey/appsec MD5 签名，**纯 Java、零 Android 依赖**）与 `BiliAppApi`（TV 扫码、`fnval=1` MP4 直链、`x/v2/view`、`x/v2/search`、`refreshToken`） |
| 登录 | Web 扫码 + Cookie + SSO → **TV 扫码 + access_key**；本地只存 `access_key / refresh_token / mid`，二维码 320→240 px |
| 播放 | 默认走单文件 MP4 + 外置播放器，ijkplayer 的 native 解码内存不进主进程；失败自动回落内置链路 |
| 抽奖 | 新增 `LotteryApi` + `LotteryActivity` + 菜单入口，**只读**查询动态抽奖信息；不做自动转发/关注/参与 |
| 内存 | Glide MemoryCache 8 MB + BitmapPool 4 MB + `PREFER_RGB_565`；删 `android:largeHeap`；只打 `armeabi-v7a`；删 6 个零引用依赖 + 2 个带 native `.so` 的本地模块 |
| 构建 | `minSdk 21`（ART 原生多 dex，去掉 `androidx.multidex` 与 `MultiDex.install`）；`rootProject.name = wjbili`；release 用 debug keystore 签名、R8 + `shrinkResources` |
| 第二轮 | 直播与弹幕**物理删除**（含 `DanmakuFlameMaster` / `brotlij` 模块）；主列表强制单列、封面 `override(240,135)` + `contentDescription`；21 处请求接入手机端双通道 |

**签名算法已验证**：固定参数下与 bilimiao2 的 Kotlin `ApiHelper.getSing()` 输出逐字节一致
（`b11b01d098fff1aac8c2e579cc97b7f9`）。

## 数据层：严格 android_hd 单一身份（0.3.0）

**关于「登录走 TV」的澄清**：B 站没有「纯手机版 /x/v2/account 扫码登录」接口。bilimiao 源码
`apis/AuthApi.kt:310/327` 的二维码 URL 就是 `passport.bilibili.com/x/passport-tv-login/qrcode/*`，
客户端标识为 `android_hd`（HD/平板，appId=5）；`ApiHelper.kt:27` 明确写着「APP 版的 APP_KEY
无法使用二维码登录，现统一使用 HD 版的 APP_KEY」。所以登录与取数必须共用同一对 appkey，
「TV」只是 B 站给这类扫码接口起的路径名，不是另一套客户端身份。

| 层 | 对齐的 bilimiao 源码 | 实现 |
|---|---|---|
| 登录 | `apis/AuthApi.kt` | 二维码 / 密码（RSA）/ 短信三种方式，全部走 passport + HD appkey |
| 登录态 | `BilimiaoCommCore.kt` / `LoginInfo.kt` | `BiliAuth`：token_info + cookie_info + 稳定 buvid 统一落盘，抽出 bili_jct |
| 密码加密 | `RSAUtil.kt` | `BiliRsa`：X.509 公钥 + RSA/ECB/PKCS1Padding + Base64 |
| 请求头 | `MiaoHttp.buildRequest()` | UA(含 model/osVer) / Referer / APP-KEY / env / buvid / x-bili-mid / Cookie |
| 请求参数 | `ApiHelper.createParams()` | `BiliAppSign`：appkey/build/mobi_app/statistics/locale/ts/access_key/mid/sign |

**已清除的 web 残留**：`signWBI` 在 bilimiao 模式下短路（不再请求 WBI key）、`/wbi/` 路径
归一化成 bilimiao 使用的非 WBI 路径、剔除 `w_rid`/`wts` 参数、启动时不再主动请求匿名 web
Cookie、原版「导入/导出 web Cookie」页面替换为账号密码 / 短信登录页。bilimiao 整个
`bilimiao-comm` 里 `wbi` / `w_rid` 零命中。

`BiliAppFallback` 默认**严格模式**：即使接口报错也保持 android_hd 身份，绝不静默换回 web。
设置 → 实验室可关闭 `wjbili_app_api`（退回原版 web 身份）或打开 `wjbili_allow_web_fallback`（排障用）。
真机验证：`adb logcat -s wjbili-api` 应只看到 `bilimiao android_hd/dfca71928277209b build/1450000`，且路径不含 `/wbi/`。

**仍保留的路径差异**：bilimiao 自己也主要用 `BiliApiService.biliApi()`（`api.bilibili.com`）
而非 `app.bilibili.com/x/v2/*`；少数专有路径（`x/v2/feed/index`、`x/v2/view`、
`x/v2/account/mine`）已在 `BiliAppApi` 提供，但返回 JSON 结构与现有 Model 不同，
未替换列表解析，避免「能编译但列表全空」。

登录与后续请求**必须使用同一套 appkey**（HD：`dfca71928277209b`），全工程不得混用。

## 上游与许可证

- 底座：`https://gitee.com/RobinNotBad/BiliClient` / `https://github.com/huanli233/BiliClient`（`develop`），GPL-3.0
- API 参考：`https://github.com/10miaomiao/bilimiao2`（`network/ApiHelper.kt`、`MiaoHttp.kt`、`apis/AuthApi.kt`、`PlayerAPI.kt`），GPL-3.0
- 接口补丁参考：`https://github.com/jiabenguiyin/BiliTerminal-Revival`
- 抽奖接口依据：`bilibili-API-collect`「获取动态详情 / 抽奖信息」

两侧均 GPL-3.0。本工程复制了常量、签名逻辑与接口定义，保留上游版权声明；
分发衍生 APK 时须同样以 GPL-3.0 提供源码。根目录 `LICENSE` 为上游原文件。

## 注意

第三方客户端存在账号风控，请用小号测试。硬编码 appkey 与 build 号 `1450000` 随时可能失效。

## 0.3.0 改动（严格对齐 bilimiao 登录体系）

- 新增 `BiliAuth.java`（bilimiao `BilimiaoCommCore` 登录态）与 `BiliRsa.java`（`RSAUtil`）。
- 重写 `BiliAppApi` 登录段：二维码 local_id 改为稳定 buvid、login_session_id 用无横线 UUID，
  补齐 `web/key`、`oauth2/login`、`sms/send`、`login/sms`。
- `LoginApi` 统一三种登录方式的结果；`QRLoginFragment` 不再手写 SharedPreferences 保存。
- `SpecialLoginActivity` 改为账号密码 / 短信登录页，删除 `activity_login_special.xml`。
- `NetWorkUtil.appHeaders()` 补齐 bilimiao 的全部请求头；`ConfInfoApi.signWBI` 在
  bilimiao 模式下短路；`BiliAppFallback` 去 WBI 路径与参数、默认不再回落 web。
- `SplashActivity` 在 bilimiao 模式下跳过匿名 Cookie 检查与旧版 Cookie 刷新链。


## 0.3.1 热修复：反复启动卡在欢迎页

**现象**：冷启动能进首页，但用一会儿后从桌面再点图标，界面永远停在「欢迎使用 哔哩终端」
黑屏；进程存活、无 FATAL、无 ANR，`am force-stop` 后重启又恢复正常（真机实测）。

**根因**：`CenterThreadPool` 用 `CoroutineScope(Dispatchers.IO)` 作为全局单例，且没有
`SupervisorJob`。任何子协程的未捕获异常都会取消整个 scope，之后所有 `launch` 的任务被
静默丢弃——`SplashActivity` 的首页跳转任务恰好跑在这个 scope 里，于是永远不执行。

**连带问题**：`x/player/playurl` 偶发返回 HTML 风控页时，`NetWorkUtil.getJson` 重试 3 次后
返回 `code=-1000` 的 errorJson；`PlayerApi.getVideo` 不做 `code`/`data` 校验直接
`getJSONArray("durl")`，抛 `JSONException`，正是污染协程 scope 的典型来源。

修改：

| 文件 | 处理 |
|---|---|
| `SplashActivity` | bilimiao 模式下跳转改走**主线程**，完全不依赖后台调度器；菜单首项解析独立成 `resolveFirstActivity()`，兼容旧 `menu_sort` 里的 `live`/`dynamic` 残留；`startActivity` 全 `Throwable` 兜底到推荐页 |
| `CenterThreadPool` | 协程体包 `try/catch(Throwable)` 收敛为日志；调度失败时回退裸线程，单个任务失败不再拖垮全局 scope |
| `BiliAppSign` | `mid=0` 视为未登录，不再注入半损坏的 `access_key`（对齐 `ApiHelper.createParams`） |
| `NetWorkUtil.appHeaders` | 未登录不带旧版 web Cookie，避免与 `android_hd` 身份混用触发风控；HTML 响应打印前 240 字符便于定位风控页/劫持页 |
| `BiliAppFallback` | 严格模式下 `-1000/-1001/-1002` 网络错误直接抛明确 `IOException`，不再把 errorJson 交给上层解包 |
| `PlayerApi.getVideo` | 校验 `code`/`data`/`durl`/清晰度表，缺任一都抛可读的 `IOException`，由 `MsgUtil.err` 显示网络错误提示 |

诊断：`adb logcat -s wjbili-pool` 看后台任务异常；`adb logcat -d | grep HTML` 看风控页片段。
`install-to-device.bat` 已加入「不杀进程、从桌面二次启动」的回归检查，期望焦点是
`RecommendActivity`/`MenuActivity` 而不是 `SplashActivity`。


## 0.4.0：抽奖改成「动态流」（不再手输 ID）

用户反馈「抽奖功能不是这样的，是类似动态的那种感觉」，所以把 0.2/0.3 的
**「输入动态 ID → 查一段纯文本」表单**整个换掉。

### 数据源换成动态流

旧链路用的 `api.vc.bilibili.com/lottery_svr/v1/lottery_svr/lottery_notice`
在 2026 年对真实动态 ID 也稳定返回 `code=-9999 服务系统错误`，接口已废弃。
B 站也没有公开的「抽奖广场」列表接口——抽奖本身是挂在**动态**上的。

现在走 `x/polymer/web-dynamic/v1/feed/all`（B 站动态流）：
带 `android_hd` appkey 签名 + `access_key` 实测 `code=0`、约 20 条/页，
含 `has_more` / `offset` 游标分页。从流里识别抽奖动态并解析成卡片，
这才是「像刷动态」的形态。

### 页面能力

| 项 | 实现 |
|---|---|
| 卡片 | UP 头像 / 昵称 / 时间 / 状态徽标 / 正文 / 配图 / 奖品 / 开奖时间 / 转发·评论·赞 |
| 交互 | 下拉刷新、上拉翻页、全部 / 进行中 / 已开奖 筛选、点卡片进详情 |
| 详情 | 完整正文、奖品、开奖信息、互动数、打开原动态（浏览器）、复制链接 |
| 补内容 | 本地缓存累积（离线可刷，上限 60 条）、右上角 `+` 手动加入并自动读剪贴板 |
| 只读 | 不自动转发 / 关注 / 参与，避免账号风控 |

### 需要如实说明的密度问题

抽奖动态在**关注流**里天然稀疏：实测连扫 5 页 101 条动态只有 2 条明确抽奖。
试过话题流 `feed/topic`（`topic_id=2976` 命中 0）、动态搜索（412 风控）、
`feed/all?type=lottery`（参数无效），都没有可用的「抽奖广场」源。
因此这里**不放假数据**：一次刷新连续扫 6 页、命中结果落本地缓存长期累积，
再提供手动加入兜底。列表内容多少取决于关注的 UP 主。

奖品与开奖时间由正文正则解析（`【奖品】`、`抽 N 位`、`X月X日开奖` 等），
状态按「恭喜 / 中奖名单 / 已开奖」判定，**以原动态为准**。

### 稳定性

延续 0.3.1 的教训：单条动态解析失败一律跳过，网络任务全部包在 try/catch 内，
异常只更新界面文案，不会冒泡到全局协程调度器导致启动卡死。
图片全部 `override` 小尺寸 + `PREFER_RGB_565` + 禁用磁盘缓存。


## 0.5.0：界面焕新（不改功能，只改观感）

| 范围 | 改动 |
|---|---|
| 设计规范 | 深色三层底色 + 1dp 描边 + 12dp 圆角；强调色统一 B 站粉 `#FB7299`；主按钮粉底白字、次按钮深底粉字，触控高度 ≥44dp |
| 全局顶栏 | 44dp 高、15sp 加粗标题、13sp 次级色时钟，返回箭头放大到 14dp（31 个布局批量统一） |
| 菜单页 | 一列灰按钮 → 图标底座 + 标题 + 箭头的卡片菜单；当前页粉色高亮；未读消息改为右侧粉色角标；顶部显示版本与登录状态 |
| 视频卡片 | 16:9 圆角封面、标题 13sp、播放量粉色图标、UP 名次级色；修复列表复用后 UP 名/播放量消失的问题 |
| 视频详情 | 封面圆角 + 时长胶囊；播放量/弹幕/时间/BV 号/标签/简介合并为一张数据卡；播放为主按钮，稍后再看/缓存/转发为次按钮 |
| 抽奖动态 | 分段胶囊筛选（粉底=选中）、状态胶囊徽标、浅粉奖品信息块、圆角配图；详情页改为返回箭头标题栏 + 主次按钮 |
| 搜索/登录/设置/对话框 | 44dp 胶囊搜索框、16dp 圆角二维码白卡、44dp 登录输入框与粉底登录键、粉色分组标题、去 alpha 叠层的对话框 |

构建：`clean assembleRelease` 已通过（R8 + 资源压缩），产物在 `dist/`。
真机效果未截图验证（未连接真机）。


## 0.6.0：简单版 / 复杂版 + 自动抽奖 + 账号密码登录

### 两个版本

| | 简单版 | 复杂版 |
|---|---|---|
| APK | `dist/wjbili-0.6.e-simple-release.apk` | `dist/wjbili-0.6.f-complex-release.apk` |
| 包名 | `com.RobinNotBad.BiliClient`（与 0.5.0 同包名，可直接覆盖升级） | `com.RobinNotBad.BiliClient.complex`（可和简单版同时安装） |
| 版本 | 0.6.e（versionCode 9） | 0.6.f（versionCode 10） |
| 桌面名称 | 哔哩终端 | 哔哩终端·全功能 |
| 包含 | 0.5.0 全部功能 + 自动抽奖 + 账号密码登录修复 | 简单版全部 + 直播 / 弹幕 + 动态、追番、创作中心、大会员、公告、教程、首次引导、更新检查、入站必刷 |

复杂版菜单：推荐、热门、入站必刷、直播、搜索、动态、我的、消息、缓存、设置（登录前隐藏动态 / 我的 / 消息；菜单项可在 设置 → 菜单设置 里逐项开关）。
动态角标来自启动时拉取的关注流更新数，消息角标与简单版一致。

### 抽奖：去掉界面，改成后台自动参与

- 移除了「抽奖」菜单入口、抽奖列表页 / 详情页及对应适配器；界面里不再有抽奖板块。
- 应用启动时（节流 2 小时）后台扫描关注流 3 页，找出进行中的抽奖动态，解析正文要求并按「关注 → 点赞 → 转发 → 评论」顺序依次执行。
- 「无需 / 不用 / 不必 / 不需要 / 免 + 动作」以及「已关注 / 已点赞 / 已转发 / 已评论」不算动作；正文没有明确动作的抽奖动态直接跳过。
- 本地去重（最多记 300 条）、动作间隔 1.2 秒、每日最多参与 20 条；单个动作失败不会中断，会记下动作与错误码。
- 设置 → 实验性功能：`自动抽奖（无界面）` 开关（默认开）、`自动评论内容`（默认「参与抽奖」）。
- 接口通道：关注 / 评论走 App 签名（`x/relation/modify`、`x/v2/reply/add` type=17），点赞 / 转发走 Web Cookie + CSRF（`x/dynamic/feed/dyn/thumb`、`x/dynamic/feed/create/dyn`）。
- 说明：写接口没有在真机上实测（开发机未连接手表），首次使用可先观察设置页里的开关与结果提示；遇到风控或接口变化会跳过并记录错误。

### 账号密码登录

- 补齐 -105 极验链路：遇到验证码时打开内置极验网页（`assets/geetest-validator`，离线可用），验证完成后自动带上 `gee_challenge / gee_seccode / gee_validate / recaptcha_token` 重试一次。
- 常见错误码改为中文提示：-629 操作频繁、-400 / -404 参数或账号问题、-105 需要验证、-652 / -653 账号异常等。
- 需要 `tmp_token`（短信 / 设备二次验证）时明确提示「当前账号需要二次验证，请改用二维码或短信登录」。
- 登录页保留扫码与账号密码两个入口，密码登录成功写入的登录态与扫码登录一致。


## 0.6.e / 0.6.f：UI/UX 升级（ui-ux-pro-max）

按选定技能 `ui-ux-pro-max` 的规则，对两版共用的深色界面做了一轮系统性打磨（版本名保持 0.6.e / 0.6.f，versionCode 升到 9 / 10，可直接覆盖安装）。

### 设计令牌（对比度实测）

| 令牌 | 旧值 | 新值 | 说明 |
|---|---|---|---|
| `text_tertiary` | `#6C7686` | `#8C96A8` | 对 surface_high 4.94:1、对 bg 6.38:1（旧值仅 3.2~4.1） |
| `pink_deep` / `pink_deep_pressed` | — | `#C63C68` / `#A92F57` | 粉底白字专用：白字对比 4.94:1 / 6.50:1（旧粉底仅 2.64） |
| `stroke_control` | — | `#6E7A90` | 输入框/搜索框描边，对 surface_high 3.40:1（旧 `stroke` 仅 1.32） |
| `error` | — | `#FF8A8A` | 字段级错误文字，对 bg 8.39:1 |
| `touch_min` / `topbar_height` | 44dp | 48dp | 最小触控目标与顶栏高度 |
| 间距/字号/动效 | — | `space_1..5`、`FieldStyle`、`TextAppearance.Bili.*`、`motion_*.xml` | 4/8dp 节奏、统一排版层级、120–240ms 动效令牌 |

技能默认生成的浅色 Web 设计系统（Hero 区、Google Fonts Inter 等）与本项目既定深色手表客户端不符，只采纳了其中**对比度、触控、无障碍、动效克制**的通用规则；字体沿用系统字体（避免 APK 膨胀与中文覆盖问题）。

### 页面与组件改动

- **账号密码登录页（重点）**：重排为「页头说明 → 方式切换 → 带常驻标签的账号/密码字段 → 主按钮 → 返回扫码 → 协议说明」；密码可见性切换（48dp 眼睛按钮）、字段级错误提示（紧贴字段 + `accessibilityLiveRegion` 读屏播报）、表单级错误区、短信验证码 60 秒倒计时、登录/发送按钮内 loading 文案并禁用重复点击、IME 完成键直接提交、`importantForAutofill` / `autofillHints`。
- **二维码登录页**：“账号密码 / 短信登录”升级为粉色加粗主推入口；二维码状态 `scanStat` 支持读屏播报；辅助说明与协议提示；两个入口行加高到 48dp。
- **菜单页**：卡片圆角菜单加入错峰入场（淡入 + 12dp 上移，30ms 步进、最多 8 项、系统关闭动画时直接落终态）；当前页卡片加粉色描边；装饰图标移出无障碍树；访客副标题改为“登录可扫码或账号登录”。
- **搜索页**：搜索按钮改为 48dp 独立图标按钮（`contentDescription="搜索"`），输入框加高到 48dp 并改用 `actionSearch`；无历史记录时显示图标 + 引导文案；长按删空历史立即切到空状态；搜索栏收起的 200ms 延迟隐藏改为带状态判断，修复快速回滚时搜索框消失的旧问题；尊重系统“移除动画”。
- **空/载/错状态**：列表空态统一为 48dp 空收件箱图标 + 14sp 次级色 + 下一步提示（“下拉可以刷新，或稍后再来看看”）；加载图补 `contentDescription="加载中"`；加载失败提示改为“加载失败，请检查网络后下拉重试”。
- **播放器（两版布局同步）**：右侧可滚动工具行、右侧竖排按钮、调试按钮放大到 48dp；底部 5 个主控制键在窄屏宽度约束下做 44×48dp（图标视觉尺寸不变）；15 个图标按钮全部补齐 `contentDescription`。
- **视频详情页**：点赞/投币/收藏三列由 0.3 权重改为等分 1（消除右侧 10% 空白），整列 54dp 可点并带水波纹，图标从读屏树隐藏；“合集”行与“播放”按钮加高到 48dp。
- **消息 / 我的 / 设置**：消息页 5 张卡片改为自适应高度 + 4dp 间距 + 内层最小 48dp；文字 12sp→14sp、`#fff` 改为 `text_primary`；“私信列表”标题补齐层级；设置项开关/单选/输入框最小高度 48dp、说明文字 11sp→12sp；用户卡片三个操作按钮 38dp→48dp；私信发送键 38dp→48dp。
- **启动页**：欢迎语 24sp 加粗、底部显示版本与版本类型（简单版 / 全功能版）；系统关闭动画时跳过打字机直接显示完整文案；`onDestroy` 取消定时器。
- **顶栏**：30 个布局的 `pageName` / `timeText` 统一引用 `@dimen/topbar_height`（48dp），页面标题 15sp→16sp。

### 无障碍与细节

- 布局内所有 `*_go` / `*_icon` 指向箭头等纯装饰图标批量标记 `importantForAccessibility="no"`（81 处）；可点图标按钮补齐读屏名称（搜索、密码显隐、播放器 15 键、私信发送、保存图片等）。
- 补齐 `icon_eye` / `icon_eye_off` / `icon_close` / `icon_empty_message` 四个矢量图标，风格与现有 24dp 图标一致。
- 固定内联字号的 `#fff` / 硬编码粉色（消息、我的、用户卡片、回复卡片等）改为语义色令牌；`activity_setting_main` 里误写的 `layout_height="35sp"` 修正为 48dp。

### 构建与验证

- 命令：`gradlew.bat clean assembleSimpleRelease assembleComplexRelease`，结果 **BUILD SUCCESSFUL**。
- 产物：`dist/wjbili-0.6.e-simple-release.apk`（5,659,898 B，versionCode 9）、`dist/wjbili-0.6.f-complex-release.apk`（6,373,190 B，versionCode 10）。
- aapt2 / apksigner / dex 校验：包名、版本、应用名正确；两版均含 `AutoLotteryManager`、`GeetestActivity`、`SpecialLoginActivity`、`MotionUtil` 与新资源 `pink_deep` / `stroke_control` / `icon_eye` / `icon_empty_message`；均无 `LotteryActivity`；复杂版独有 `LiveInfoActivity`、`DynamicActivity` 与 `libbrotli.so` / `libndkbitmap.so`。
- 说明：开发机未连接手表，本轮未做真机截图与点击回归；AGP 7.4 增量资源合并在改资源后会报 `Unable to locate resourceFile (...m3_sys_motion_easing_linear.xml)`，需删除 `app/build/intermediates/merged-not-compiled-resources` 或先 `clean` 再构建。


## 0.6.e 最轻量版 / 0.6.f 全功能版：极限瘦身

围绕「最轻量」目标，对 0.6.e 做了体积、依赖、资源三层压缩，同时保留 0.6.f 的全部功能（两版 versionCode 11 / 12，可直接覆盖安装）。

| 项目 | 旧 0.6.e（vc9） | 新 0.6.e 最轻量版（vc11） | 旧 0.6.f（vc10） | 新 0.6.f（vc12） |
|---|---|---|---|---|
| APK 体积 | 5,659,898 B（5.66 MB） | **2,853,127 B（2.85 MB，−49.6%）** | 6,373,190 B | **5,973,148 B（−6.3%）** |
| 原生库 | 3 个 ijk .so（约 2.31 MB） | **无任何 .so** | 3 个 ijk + brotli + ndkbitmap | 不变 |
| DEX | 约 1.46 MB | 约 1.27 MB（R8 全包混淆裁剪） | 约 1.6 MB | 约 1.6 MB |
| 内置播放器 | 有 | **移除**（后台取 MP4 直链 → 外置播放器） | 有 | 保留（含回落） |

- **0.6.e 去掉内置 ijkplayer**：`simpleCompileOnly` 只参与编译，R8 常量折叠 `BuildConfig.BUILTIN_PLAYER=false` 后裁掉 `PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity` 及全部 `tv.danmaku.ijk` 代码；`src/simple/AndroidManifest.xml` 同步移除组件声明，设置页隐藏内置播放器设置与选项。在线播放（视频单选/多 P/番剧）统一在后台线程取流，优先用设置里选的凉腕 / 小电视专用 Intent，否则通用 `ACTION_VIEW`；无可用播放器时弹窗提示安装凉腕/小电视或改用 0.6.f。
- **修复外置播放路径**：旧版在外置播放点击回调（主线程）里同步请求取流接口，会触发 `NetworkOnMainThreadException` 并静默回落到内置播放器，实际不可用；现改为 `CenterThreadPool` 后台取流并在主线程拉起播放器（0.6.f 的外置分支同步修复）。
- **R8 全包裁剪**：移除 `-keep class com.RobinNotBad.BiliClient.** {*;}`（此前导致整个 App 不可优化/混淆），只保留控件构造、Fragment 无参构造、Glide GeneratedAppGlideModule、EventBus `@Subscribe`、Parcelable `CREATOR`、`@JavascriptInterface`、Java 序列化字段、清单组件等最小 keep；去除 `SourceFile` / `LineNumberTable`；打包排除 `META-INF/*.version`、`CHANGES`、`README`、`DebugProbesKt.bin`。
- **资源精简**：极验验证页去掉 jQuery（4 处 DOM 操作改为原生 JS，删除 80 KB `jquery.js`）；`icon` / `mtvplayer` / `aliangplayer` / `akari` / `akari_noround` 5 张 PNG 转 WebP（q85，带透明），两版共省约 160–240 KB。
- **校验**：`clean assembleSimpleRelease assembleComplexRelease` BUILD SUCCESSFUL（4m 12s）；两版 aapt2 版本/包名/清单、apksigner v1+v2 验签通过；R8 mapping/seeds 核对 JS 桥 `postMessage`/`close`、EventBus、Glide 模块、Parcelable、Serializable 字段均已保留；简单版 APK 内无 `.so`、无 `tv/danmaku/ijk`、无三个播放器 Activity；未做真机回归（无 adb 设备）。

## 0.6.e 补回自带轻量播放器（系统 MediaPlayer）

0.6.e 仍然保持「无 ijk、无 `.so`」的最轻量路线，但不再依赖外置播放器才能看视频：新增纯 Java 的 `LitePlayerActivity`，直接用 Android 系统 `MediaPlayer` + `SurfaceView` 播放，体积只增加约 10 KB。

| 项目 | 0.6.e 简单版（vc13） | 0.6.f 复杂版（vc13） |
|---|---|---|
| 自带播放器 | **轻量播放器**（系统 MediaPlayer，零原生库） | 内置 ijk 播放器（含弹幕 / 清晰度 / 分 P） |
| 在线播放默认 | 后台取流 → 自带轻量播放器；设置里选凉腕 / 小电视则走外置 | 内置 ijk 播放器 |
| APK 体积 | **2,864,487 B（2.86 MB）**，无任何 `.so` | **5,976,501 B（5.98 MB）**，5 个 `.so` |
| MD5 | `3d04304902f320ed290978da8532d769` | `cf83ad6c32519e0859f6a173aca69e66` |

- **播放能力**：点击画面显隐控制层、播放/暂停、拖动进度、±10 秒、横竖屏切换、显示缓冲与时间、自动隐藏控制层（暂停时不隐藏）、错误面板（重试 / 退出）；支持从上次位置续播、循环播放、外挂音轨（`audio_only` / 本地 `.m4a`）与媒体键暂停。
- **在线请求**：`MediaPlayer.setDataSource(context, uri, headers)` 携带 `Referer: https://www.bilibili.com/`、已登录 Cookie 与 Web UA；本地文件支持路径与 `content://`。
- **历史记录**：退出时若为在线视频（`aid>0 && cid>0 && mid!=0`）且位置有效，后台调用一次 `HistoryApi.reportHistory`。
- **设置页**：简单版恢复并默认选中「轻量播放器」卡片；仍可主动切到凉腕 / 小电视外置播放器；主设置页也显示「轻量播放器设置」入口（vc13 起，只列轻量播放器实际读取的 5 项）。
- **局限（如实说明）**：轻量播放器没有弹幕、字幕、清晰度切换、分 P 切换；背景播放仅音频模式有效（视频页面退出后 Surface 销毁会暂停）；解码能力取决于系统 `MediaPlayer`（B 站 `fnval=1` 返回的 MP4 H.264/AAC 预期可用）。
- **构建与校验**：`clean assembleSimpleRelease assembleComplexRelease` **BUILD SUCCESSFUL in 15m 52s**（日志 `_check/build_0.6ef_fix.log`）；两版 aapt2 版本/包名/清单、apksigner v1+v2 验签通过；simple 清单含 `LitePlayerActivity` 且无 ijk 播放器 Activity，complex 不含 `LitePlayerActivity`；dexdump 确认 `LitePlayerActivity` 的 `onCreate`/`onPause`/`onResume`/`onDestroy`/`surfaceCreated`/`surfaceDestroyed`/`finish`/`onKeyDown` 等回调均原样保留。未做真机安装回归（开发机无 adb 设备）。

## 0.6.e / 0.6.f：代码审查加固（vc13）

按 `ui-ux-pro-max` 的小屏/触控规则复查「自带轻量播放器」后，修复了以下问题并重建两版（versionName 仍为 `0.6.e` / `0.6.f`，versionCode 12 → 13，可直接覆盖安装）：

- **多 P / 未预加载视频续播与弹幕地址**：简单版 `PlayerApi.resolveLiteUrl()` 对 UGC 优先调用 `getVideo(playerData, false)`，带回完整 `videoUrl` / `progress` / `danmakuUrl` / 清晰度；web 取流失败才回落 `BiliAppApi.getMp4Url()`，并补 `https://comment.bilibili.com/<cid>.xml`，外置播放器不再缺弹幕地址。外置路径保留 app 优先、失败回落 web，并补 local/live 直链保护。
- **空指针**：`VideoInfoFragment.playClick()` 在 `playerData == null` 时提示「视频信息仍在加载，请稍候」，不再因网络慢先点播放而闪退。
- **重试取新流**：轻量播放器错误面板「重试」对本地/已有直链直播直接重播，在线视频改走 `PlayerApi.refreshLiteUrl()` 重新取流（旧直链过期也能恢复）。
- **超时与生命周期**：`prepareAsync()` 增加 15 秒超时（超时显示「加载超时，请检查网络后重试」）；新增退出标记避免异步回调在退出后启动播放；`onBackPressed()` 遵守 `back_disable`，屏幕返回键始终可直接退出；进度只上报一次。
- **常亮按状态控制**：移除布局与 `onCreate` 的无条件常亮，仅 `PREPARING / PREPARED / PLAYING` 保持亮屏，暂停、错误、退出自动恢复熄屏。
- **续播与状态**：`startPrepare()` 重置残留位置；`onPrepared()` 先 `seekTo(startPos)` 再 `start()`，避免续播先闪播 0 秒；音频模式状态文案按状态显示「音频播放中 / 已暂停 / 加载中…」。
- **简单版设置入口**：不再移除 `SettingTerminalPlayerActivity`；主设置页卡片改「轻量播放器设置 / 循环 · 续播 · 横屏 · 听视频」，进入后只列 `player_loop`、`player_background`（注明仅音频模式有效）、`player_autolandscape`、`player_from_last`、`player_audio_only` 5 项；复杂版列表保持完整。
- **小方屏错误面板**：错误文案压缩并截断超长异常（≤44 字 + 一行去向提示），错误面板 margin/padding 16→12dp、错误文字 12sp 限 6 行、按钮保持 48dp；`SeekBar` 高度 40→44dp，底部控制栏仍低于 240dp 屏幕高度。
- **校验**：simple 65 个 activity（含 `LitePlayerActivity`、`SettingTerminalPlayerActivity`，不含 `PlayerActivity`/`JumpToPlayerActivity`），无 `.so`，dex 中 `tv/danmaku/ijk` 0 次；complex 79 个 activity（含 ijk `PlayerActivity` / `JumpToPlayerActivity`，不含 `LitePlayerActivity`），保留 5 个 `.so`；两版 `minSdk 21 / targetSdk 26`，apksigner v1+v2 通过；`dexdump` / mapping 确认 `PlayerApi.refreshLiteUrl` 已内联进 `retryPlayback`、`prepareTimeoutRunnable` 与 `tvAudioStatus` 字段保留，资源收缩未误删 `activity_lite_player` / `lite_*` / 播放控制图标。校验日志 `_check/verify_0.6ef_fix.txt`。
- **未做项**：开发机无 adb 设备，未做真机回归；建议真机重点手测：在线单 P / 多 P 续播、本地 MP4 / M4A、循环播放、横屏、暂停/返回后熄屏与进度上报、断网/过期直链错误重试、240×240 小屏错误面板按钮可点。

## 0.6.e / 0.6.f：界面按屏幕大小自动适配（vc14，已由 vc15 回退）

> 说明：vc14 的「短边统一 240dp 全局强制缩放」并非用户本意（非方屏设备会被强制改比例），vc15 已恢复为系统默认屏幕分辨率 + 原「界面设置」手动调节；下方 vc14 记录仅作历史留档，见末尾 vc15 一节。

两版统一加入按屏幕分辨率自动缩放：**不再依赖固定 240×240 px，也不用手动调 DPI**，versionCode 13 → 14（可直接覆盖安装）。

- **自动适配算法**（`BiliTerminal.getFitDisplayContext()`）：以「屏幕短边 = 240dp」为设计基准，按短边像素自动计算 `densityDpi`，并同步重算 `screenWidthDp / screenHeightDp / smallestScreenWidthDp`、固定 `fontScale=1.0` 防止系统大字体撑爆小屏。例：240×240 px → 160dpi；320×320 px → 213dpi；360×360 px → 240dpi；480×480 px → 320dpi；480×800 px 按短边 480 → 320dpi（横竖屏同一个缩放基准，不随旋转跳变）。所有 Activity、`LitePlayerActivity`、`SplashActivity`、Application 上下文统一生效，布局里的 `dp/sp` 随屏幕等比缩放。
- **手动调节仍保留**：`界面设置 → 设置Density` 默认显示自动计算值（如 `213(自动)`）；手动填写 ≥72 的 density 会覆盖自动适配；「界面大小」倍率默认 `1.0`，是在自动适配基础上的额外缩放；「恢复默认」回到自动适配。自动适配结果限制在 72–640dpi 安全范围内，计算采用绝对像素目标，重复 attach 不会叠加缩放。
- **轻量播放器布局**：底栏「-10s / 播放暂停 / +10s / 旋转」4 个按钮由固定 `48dp` 改为 `layout_width=0dp + layout_weight=1` 等分整行；错误面板「重试 / 退出」按钮同样改为 `match_parent` 容器内等分，任何逻辑宽度下都不会挤掉按钮；配合自动缩放，小屏按钮自动缩小、大屏自动放大。
- **界面设置页**：`SettingUIActivity` 的 Density 输入框显示自动计算结果 `(自动)`，界面大小与 Density 的说明文案同步更新（明确默认自动适配、手动值覆盖、恢复默认方式）。
- **构建与校验**：增量构建 `gradlew.bat assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 5m 7s**（日志 `_check/build_0.6ef_autofit.log`）；aapt2 badging 两版均 vc14、minSdk 21 / targetSdk 26；apksigner v1+v2 通过；simple 65 activity / 无 `.so` / 无 `tv/danmaku/ijk`，complex 79 activity / 5 个 `.so` / 无 `LitePlayerActivity`；APK 内 `activity_lite_player` 已确认 8 处 `layout_weight` 生效，`BiliTerminal.getAutoFitDensityDpi` 与自动适配配置代码保留；资源中 `desc_setting_ui` / `desc_setting_ui_density` 已更新。校验日志 `_check/verify_0.6ef_autofit.txt`。
- **当前产物**：simple `2,865,044 B（2.86 MB）`，md5 `ac407e53c908bf7c2652b4a7f2c76073`；complex `5,976,925 B（5.98 MB）`，md5 `037e2f5d932451155f1d80862d94e911`。
- **未做项**：开发机无 adb 设备，未做不同分辨率真机/模拟器实测；真机建议确认 240×240 小方屏、320×320、480×480 及横屏下标题、底栏与错误面板不裁切。`GeetestActivity`（极验网页验证）未继承 `BaseActivity`，仍是独立 WebView 页面，不受本次自动 DPI 影响。

## 0.6.e / 0.6.f：恢复原屏幕设置 + 轻量播放器增强（vc15）

按用户澄清修正 vc14：**不再把短边强制映射为 240dp**，恢复软件原有的屏幕配置体系，默认跟随设备自身屏幕分辨率/密度适配；同时把 0.6.e 自带轻量播放器补齐旋转、倍速并缩小进度条。versionCode 14 → 15（可直接覆盖安装），versionName 仍为 `0.6.e` / `0.6.f`。

- **界面适配恢复原行为**：`BiliTerminal.getFitDisplayContext()` 还原为原逻辑——默认 `dpi=1.0` 且未手动设置时直接返回原 Context，按系统默认分辨率/dp 显示（非方屏设备保持原比例）；界面设置里的「界面大小」倍率 `dpi`、「水平/垂直边距」`paddingH_percent / paddingV_percent`、「设置Density」`density`、「圆屏适配」全部保留且可用，默认值不变（`1.0 / 0 / 0 / -1 / 关闭`）。`SettingUIActivity` 的 Density 默认值改回 `<系统density>(默认)`，移除 `(自动)` 文案；`desc_setting_ui` / `desc_setting_ui_density` 恢复原说明。
- **保留局部自适应布局**：上一轮把轻量播放器底栏 4 个按钮、错误面板 2 个按钮改为 `layout_weight=1` 等分的改动保留，按钮会随页面实际宽度自动均分，不依赖全局缩放。
- **轻量播放器旋转增强**：旋转按钮由「竖屏/横屏」两态升级为「竖屏 → 横屏 → 自动旋转（跟随传感器）→ 竖屏」三态循环，点击 Toast 提示当前方向；横屏使用 `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`，自动旋转使用 `SCREEN_ORIENTATION_SENSOR`，`onConfigurationChanged` 下保持播放并重新计算画面尺寸。
- **轻量播放器倍速**：顶栏新增倍速按钮（显示 `1.0x`，非 1.0x 时高亮粉色），点击按 `0.5x / 0.75x / 1.0x / 1.25x / 1.5x / 2.0x` 循环切换，长按恢复 `1.0x`；使用系统 `MediaPlayer.setPlaybackParams`（`PlaybackParams.setSpeed`），Android 6.0+ 生效，Android 5.x 提示「当前系统不支持倍速」并保持 1.0x；倍速会记住到 `lite_playback_speed`，暂停/续播/循环后自动保持；设置失败自动回退 `1.0x`。
- **进度条缩小**：`lite_seek` 改用自定义 2dp 细轨道（`lite_seek_track`）+ 10dp 小滑块（`lite_seek_thumb`），SeekBar 仍保持 44dp 触控高度（上下各 14dp 内边距用于视觉收细），既变细又不牺牲拖动命中率。
- **弹幕**：轻量版仍不带弹幕（用户确认非必须）；复杂版 0.6.f 保持完整 ijk 播放器与原有弹幕能力。
- **构建与校验**：增量构建 `gradlew.bat assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 5m 49s**（日志 `_check/build_0.6ef_vc15.log`）；aapt2 badging 两版均 vc15、minSdk 21 / targetSdk 26；apksigner v1+v2 通过；simple 65 activity / 无 `.so` / 无 `tv/danmaku/ijk` / 含 `LitePlayerActivity`，complex 79 activity / 5 个 `.so` / 含 ijk `PlayerActivity` / 无 `LitePlayerActivity`；资源确认原设置项 `ui_scale_input` / `ui_padding_horizontal` / `ui_padding_vertical` / `density_input` / `switch_round` 均保留，自动适配文案已清除、原说明已恢复；APK 布局确认 `lite_btn_speed`、`lite_seek` 2dp 细轨与小滑块；mapping 确认 `getAutoFitDensityDpi` 已移除、`getFitDisplayContext` 保留；dex 确认 `setPlaybackParams` / `PlaybackParams`、屏幕方向与倍速提示文案已打包。校验日志 `_check/verify_0.6ef_vc15.txt`。
- **当前产物**：simple `2,867,181 B（2.87 MB）`，md5 `1ca7eef6fe3291b2511ff7916b8f6ef1`；complex `5,977,947 B（5.98 MB）`，md5 `ec6abe5e5d5bae60e1633333d1b19406`。
- **未做项**：开发机无 adb 设备，未做真机安装与运行回归；建议真机重点验证：非方屏设备默认比例与界面设置缩放/边距/Density/圆屏适配，轻量播放器竖屏/横屏/自动旋转、0.5x–2.0x 倍速（Android 6.0+）、细进度条拖动、暂停/续播后的倍速保持。
