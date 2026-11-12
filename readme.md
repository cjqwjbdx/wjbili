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
- 版本：`0.1.0-wjbili`
- **可安装 APK**：`dist/wjbili-0.1.0-release.apk`（5.34 MB，已签名，v1+v2 验签通过）

## 安装

```bash
adb install -r "./dist/wjbili-0.1.0-release.apk"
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
