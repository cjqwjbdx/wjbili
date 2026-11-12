# wjbili 设计基线（Spec）

> 状态：**已批准**。上游方案 `哔哩终端魔改方案_512MB_Android5.md v2` 已由用户审阅，本文件按 2026-11-08 确认的新范围修订，作为本工程内的设计基线。
> 路径：`$PROJECT_DIR`
>
> **0.3.0 修订（2026-11-08）**：本文 §3 / §6 / §10 中「两套身份并存、web 自动回落、TV 登录」为第一/二轮历史状态，已被 0.3.0 的「单一 android_hd 身份」取代。当前实现以文末 **§12** 为准。

---

## 1. 目标与成功标准

| 项 | 内容 |
|---|---|
| 底座 | 原版 BiliClient `huanli233/BiliClient@develop`（GPL-3.0，纯 Java） |
| 目标设备 | **Android 5.x / 512 MB RAM / 手表小方屏** |
| 核心诉求 | 内存占用低、可用；把 bilimiao 的**手机 B 站 API（appkey 身份体系）**换进来 |
| 成功标准 | ① 工程可编译、可安装；② 扫码登录 → 搜索 → 详情 → 取流 → 外置播放跑通；③ Java heap 稳态 ≤ 32 MB（`getMemoryClass()` 通常 48~64 MB）；④ 连刷 50 个视频 heap 回落、不 OOM |

## 2. 本轮确认的范围（与 v2 的差异，重要）

v2 建议「把 32 个 Api 砍到 8 个」。用户本轮明确改为：

- **除直播、弹幕外，其余功能全部保留**；抽奖「最好要有」。
- 设备是**手表/小方屏**，不是手机竖屏。
- 本轮按**方案 1：一步到可编译**执行。

由此产生两处设计修正：

1. **不能批量删 Api 类。** 保留大部分功能意味着 debug 构建（不 minify）方法数会超 65K，因此 `multiDexEnabled true` 保留；但把 `minSdk` 从 14 提到 **21**，ART 原生支持多 dex，可彻底删掉 `androidx.multidex` 依赖与 `MultiDex.install()`。
2. **保留功能 ≠ 常驻内存高。** 运行时内存主要由图片缓存、弹幕渲染、播放器 native 决定，不由 Api 类数量决定。因此本轮的内存收益靠：Glide 硬上限、去 `largeHeap`、外置播放器、只打 `armeabi-v7a`、删零引用 native 库、R8 + 资源收缩。

## 3. 架构：两套身份并存，增量迁移

```
                    ┌──────────────────── 新增：手机端身份 ────────────────────┐
  TV 扫码 ─────────▶ BiliAppApi ──▶ BiliAppSign (appkey/appsec MD5) ──▶ app.bilibili.com
  (auth_code/poll)      │                  ▲                          api.bilibili.com
                        │                  │ TokenStore (access_key/mid)  passport.bilibili.com
                        │           BiliTerminal.onCreate() 注入
                        ▼
  PlayerApi.startGettingUrl ──▶ fnval=1 MP4 直链 ──▶ 外置播放器（失败回落内置链路）
                        │
  LotteryApi ───────────┼──▶ vc.bilibili.com/lottery_notice（只读，web 身份）
                        │
                        └────────── 未迁移的 api/* 仍走 web WBI + Cookie ──────────┘
                                    (ConfInfoApi.signWBI / NetWorkUtil.webHeaders)
```

**为什么不一次性全切**：`x/v2/view`、`x/v2/feed/index` 的 JSON 结构与 web 端完全不同，Model 要逐个重写。两套并存让工程在每个中间态都能编译，也便于逐接口抓包比对。

**必须遵守**：登录与后续请求用同一套 appkey（HD：`dfca71928277209b`）。APP 版 appkey `1d8b6e7d45233436` 无法走 TV 扫码，全工程不得混用。

## 4. 组件清单

### 新增

| 文件 | 职责 | 依赖 |
|---|---|---|
| `api/BiliAppSign.java` | appkey 公共参数注入 + MD5 签名 + URL/form 构造。**纯 Java、零 Android 依赖**，可独立编译 | JDK only |
| `api/BiliAppApi.java` | 手机端 REST：播放地址（UGC/番剧 `fnval=1`）、`x/v2/view`、`x/v2/search`、TV 扫码 `auth_code/poll`、`refreshToken` | NetWorkUtil + BiliAppSign |
| `api/LotteryApi.java` | 动态抽奖信息**只读**查询（开奖时间/状态/参与人数/奖品） | NetWorkUtil.webHeaders |
| `api/BiliAppFallback.java` | 双通道取数：手机端身份优先、`code!=0`/异常自动回落 web | BiliAppApi + NetWorkUtil |
| `activity/LotteryActivity.java` | 抽奖查询页（小屏单列、48dp 触控、只读） | LotteryApi |
| `docs/*`、`README.md` | 本设计与构建说明 | — |

### 修改

| 文件 | 改动 |
|---|---|
| `util/NetWorkUtil.java` | 新增 `appHeaders()`（BiliDroid UA、`APP-KEY=android_hd`、`env=prod`、`x-bili-mid`）；`webHeaders` 原样保留 |
| `api/LoginApi.java` | Web 扫码 + Cookie + SSO → **TV 扫码 + access_key**；把 TV 状态码适配成旧 UI 期望的 `data.code` 形状 |
| `activity/settings/login/QRLoginFragment.java` | 去掉 Cookie 解析，改存 `access_key / refresh_token / mid`；二维码 320→240 px |
| `api/PlayerApi.java` | `startGettingUrl()` 默认走 `fnval=1` MP4 + 外置播放器，`catch` 后回落内置 |
| `helper/CustomGlideModule.java` | `applyOptions()`：MemoryCache 8 MB / BitmapPool 4 MB / `PREFER_RGB_565` / 禁硬件位图 |
| `BiliTerminal.java` | 删除 `MultiDex.install` 与 import；注入 `BiliAppSign.TokenStore` |
| `app/build.gradle` | minSdk 21、`armeabi-v7a` only、版本号 `0.1.0-wjbili`、删 4 个零引用依赖 |
| `AndroidManifest.xml` | 删除 `android:largeHeap="true"` |
| `settings.gradle` | `rootProject.name = "wjbili"` |

### 删除的依赖（已核实全工程零 Java 引用）

`androidx.asynclayoutinflater`、`androidx.multidex`、`org.brotli:dec`、`com.aayushatharva.brotli4j:brotli4j`。后两者带 native `.so`，是低配设备上的纯负担。
本地模块 `:brotlij` **保留**——`PlayerDanmuClientListener` 引用 `com.netease.hearttouch.brotlij.Brotli`。

## 5. 数据流与错误处理

- **取流**：`getMp4Url()` 检查 `code==0` → 取 `data.durl[0].url`；无 `durl`（该稿件只有 DASH）抛 `IOException`，由 `PlayerApi` 回落内置播放器。
- **外置播放**：Intent 附 `headers` / `referer` / `ua` extra 供凉腕、小电视等播放器读取；若播放器不认这些 extra 或 `ActivityNotFoundException`，一律回落内置。
- **登录**：TV `poll` 码 `86039/86090/86038/0` 映射到旧 UI 的 `86101/86090/86038/0`；成功时把 token 放进适配 JSON，`QRLoginFragment` 写入 SharedPreferences。
- **抽奖**：`code != 0` 或 `data` 无 `lottery_id` 时返回 `null`（不是抽奖动态）。**不做**自动转发/关注/参与（写操作有账号风控，且与低内存目标无关）。
- **请求生命周期**：`NetWorkUtil` 的 OkHttpClient 已是单例；`BiliAppApi.postJson` 用 try-with-resources 关闭 Response，避免 512 MB 上连接泄漏。

## 6. UI 约束（手表小方屏）

按 `ui-ux-pro-max` 检索到的适用规则（已排除不匹配的 VisionOS 深度分层/眼动悬停结果）：

1. **按需加载**：列表封面只在可见时加载，禁止一次性预取整页；Glide 列表项统一 `override(240, 135)`。
2. **图片尺寸/格式**：`PREFER_RGB_565`、缩略图尺寸硬限制，不解码原图。
3. **稳定加载反馈**：骨架/进度条保持布局稳定，避免闪烁 spinner 或冻结 UI。
4. **内容图文本替代**：封面必须有 `contentDescription`（标题），不能为空。
5. **小屏结构**：单列、触控区 ≥ 44 dp、去掉多栏与横滑、避免固定宽度容器；字号正文 ≥ 12sp、行高 1.5。

> 第二轮已全部落地，逐项实现见 §10.4。骨架屏未单独引入（原工程的 `loading_info` / `placeholder` 已提供稳定反馈，再加一层会多占内存）。

## 7. 内存预算

| 项 | 预算 |
|---|---|
| ART 基线 | 8~12 MB |
| Glide MemoryCache / BitmapPool | 8 MB / 4 MB（已写死） |
| 列表数据 / JSON | 3~5 MB |
| 弹幕渲染 | 0（目标，见下） |
| ijkplayer native | 0（外置播放器路径） |
| 余量 | ≥ 20 MB |

配置：`minSdk 21` / `armeabi-v7a` / `resConfigs zh` / `shrinkResources true` / `minifyEnabled true`（release）/ 无 `largeHeap` / 单进程。

## 8. 测试

**已通过（本轮）**

- `BiliAppSign.java` 用 `javac` 独立编译通过（JDK 21）。
- 签名算法逐字节对齐 bilimiao Kotlin 实现：固定参数下 Kotlin 参考 `b11b01d098fff1aac8c2e579cc97b7f9` == Java 实现 `b11b01d098fff1aac8c2e579cc97b7f9`。
- 被调用的现存方法签名全部核对（`Logu.e(tag,info)`、`QRCodeUtil.createQRCodeBitmap(String,int,int)`、`SharedPreferencesUtil.get/putString/getLong/putLong`、`NetWorkUtil.getJson/post/refreshHeaders`）。

**待真机 / 待完整构建（见 `BUILD.md`）**

`adb shell dumpsys meminfo com.RobinNotBad.BiliClient`、`getMemoryClass()`、连刷 50 个视频 heap 回落、`-404` 风控回落、`access_key` 过期续期、外置播放器是否读取 header extra、`x/v2/view` 与 `x/v2/search` 返回字段核对。

## 9. 风险与未决项

- **appkey 硬编码**：第三方客户端密钥与 build 号 `1450000` 随时可能被风控；需要预留「切换新 build 号」的开关。别用主账号。
- **`fnval=1` 并非所有稿件都给 MP4**：部分新稿件只有 DASH，走回落路径。
- **外置播放器 header**：B 站 CDN 校验 Referer/UA，若播放器忽略 extra 会 403，需真机确认；必要时自建本地代理转发（会增加内存，不推荐）。
- **`x/v2/view` / `x/v2/search` 的 JSON 结构未核对**，Model 迁移前必须抓包。
- **两套身份并存**：第二轮改为 `BiliAppFallback` 双通道（手机端优先、web 回落），WBI/Cookie 类因此保留。彻底删除需先抓包核对 12 个接口的 app 端字段，见 §10.3。
- 上游 2.9.8-fix 只有 APK、公开仓库未同步源码，源码基线就是 `develop` / `v2.9.5-fix` 这一带。

## 10. 第二轮执行结果（已完成）

### 10.1 直播：物理删除 ✅

删除 `activity/live/*`（3 个）、`SearchLiveFragment`、`LiveCardAdapter`、`LiveApi`、`LiveInfo`、`LivePlayInfo`、`activity_live_info.xml`，清掉 MenuActivity / SearchActivity（4→3 tab）/ DynamicAdapter / UserDynamicAdapter / TerminalContext / AndroidManifest 的全部入口。

**偏差**：保留 `model/LiveRoom.java`。它被 `DynamicHolder`（动态中的直播卡片）、`DynamicApi`、`UserInfoApi`、`UserInfo` 引用，删掉会连锁破坏「动态」「我的空间」等非直播功能，而它只是一个纯 POJO，既无 native 库也不常驻内存。动态卡片改为只展示不跳转。

### 10.2 弹幕：物理删除 ✅

- 用带自检的脚本从 `PlayerActivity.java`（3105 行）结构化剥离 ~90 处弹幕调用，源码 123.6 KB → 105.0 KB；内置播放器的播放、倍速、字幕、分 P、互动视频等能力全部保留。
- 删除 `DanmakuApi` / `DanmakuElem` / `DmSegMobileReply` / `ProtobufParser` / `PlayerDanmuClientListener`。
- 从 `settings.gradle` 移除 `:DanmakuFlameMaster` 与 `:brotlij` 两个模块并删掉目录；`app/build.gradle` 同步移除两个 project 依赖与零引用的 `protobuf-javalite`。
- `activity_player.xml` 里的自定义 `DanmakuView` 换成占位 `View`（已 GONE），弹幕按钮隐藏；`-keep class com.netease.hearttouch.brotlij.**` 混淆规则删除。
- 播放器设置页 9 个已失效的弹幕开关移除。

### 10.3 API 迁移：改为「双通道 + 自动回落」 ⚠️ 与 §10 原计划有偏差

原计划把 `VideoInfoApi / SearchApi / RecommendApi` 直接迁到 `x/v2/*` 并重写 Model，再删掉 WBI/Cookie 类。**实际未这么做**，原因：`x/v2/view`、`x/v2/search`、`x/v2/feed` 的返回 JSON 结构与 web 端不同，本机没有真机抓包样本，硬改只会产出「能编译但列表全空」的 APK；`ConfInfoApi.signWBI` 还被 12 个 Api 依赖，删掉会让整个工程无法编译。

改为增量方案：
- 新增 `BiliAppSign.signExistingUrl()`：给已有 URL 追加 appkey 公共参数 + `access_key` 并重算 sign。
- 新增 `BiliAppApi.webViaApp()`、`BiliAppFallback.get()`：先以**手机客户端身份**请求（路径与返回结构不变，现有 Model 直接复用），`code != 0` 或抛异常时自动回落原 web 链路。
- 已接入 8 个 Api、共 21 处请求（Article / Dynamic / Recommend / Reply / Search / Series / UserInfo / VideoInfo）。
- 实验室设置里新增「手机端 API 通道」开关（`wjbili_app_api`，默认开），真机若被风控可一键整体关闭，无需重新编译。
- `SplashActivity` 跳过旧 Cookie 刷新链（每次启动 3 次请求），仅当从旧版升级、只有 Cookie 没有 `access_key` 时才走；`CookiesApi.checkCookies()` 保留，web 回落仍需要匿名 buvid3。

**因此 `ConfInfoApi / CookieRefreshApi / CookiesApi / DmImgParamUtil` 保留**。要彻底删除必须先抓包核对 12 个接口的 app 端响应字段，属于真机验证阶段的工作。

### 10.4 小屏 UI 约束 ✅

- 主列表 `BaseActivity` / `RefreshListFragment` / `SearchFragment` 三处 `getLayoutManager()` 强制单列，不再启用横屏三栏（三栏会同时解码 3 倍封面）。
- `VideoCardHolder`：列表封面 `override(240, 135)`、`contentDescription` = 标题、去掉淡入过渡（稳定加载反馈）、保持 `PREFER_RGB_565` + 不落磁盘缓存。
- 抽奖页：单列、控件 48 dp（≥ 44 dp 触控区）、正文 14 sp、行高 1.5、结果区用确定文案而非闪烁 spinner。

### 10.5 抽奖入口 ✅

新增 `LotteryActivity` + `activity_lottery.xml` + Manifest 条目 + 菜单「抽奖」项。支持手动输入动态 ID，也支持 `dynamic_id` extra 预填自动查询。只展示开奖时间 / 状态 / 人数 / 奖品 / 我的状态，**不做**自动转发、关注、参与。

### 10.6 未做（明确留白）

- **B 档 gRPC `PlayView` 兜底**：`playurl.proto` 16 KB、零 import，可用 `protoc --java_out=lite` 生成 Java 类；但本轮已把 `protobuf-javalite` 依赖删掉，要做得先加回来，且需修上游两个 bug（帧头长度应为 4 字节大端、`OkHttpClient` 必须单例）。留给真机确认 `fnval=1` 覆盖率后再决定。
- **`multiDexEnabled` 是否可关**：见 `BUILD.md` 的 release 产物实测数据。
- **动态详情页内联抽奖卡片**：本轮用独立查询页 + 菜单入口代替，避免在 RecyclerView 里发起带生命周期风险的网络请求。

## 11. 许可证

上游 BiliClient 与 bilimiao2 均为 **GPL-3.0**，协议兼容。本工程实际复制了常量、签名逻辑与接口定义，须保留上游版权声明并注明来源；分发衍生 APK 时需以 GPL-3.0 提供对应源码。工程根目录 `LICENSE` 为上游原文件。

---

## 12. 0.3.0：严格对齐 bilimiao 的登录与身份体系

### 12.1 事实核查结论（源码级）

| 问题 | bilimiao2 源码事实 |
|---|---|
| 二维码登录 URL | `AuthApi.kt:310` `https://passport.bilibili.com/x/passport-tv-login/qrcode/auth_code`；`:327` `.../qrcode/poll` |
| 是否存在 `x/v2/account/qrcode/*` | 不存在。唯一 `x/v2/account/mine` 是登录后取用户信息 |
| 客户端身份 | `mobi_app=android_hd`、`APP-KEY: android_hd`、`appId=5`（`BiliGRPCConfig.kt` 注释「5为安卓平板APP」） |
| 登录 appkey 与取数 appkey | 同一对 `dfca71928277209b / b5475a88…`，`createParams` 默认值统一注入 |
| 为何不用 `1d8b6e7d45233436` | `ApiHelper.kt:27`：「APP 版的 APP_KEY 无法使用二维码登录」；全项目无该 key 的调用 |
| 是否存在 WBI | `bilimiao-comm` 全目录 `wbi` / `w_rid` 零命中；推荐用 `x/web-interface/index/top/feed/rcmd`（非 wbi） |
| 登录态存储 | `filesDir/auth_hd`（AES 加密）+ `CookieManager`；REST 用 `access_key` 参数，gRPC 用 `authorization: identify_v1` |

结论：**「登录走 TV」不是另搞一套，而是照抄 bilimiao 的必然结果**。B 站没有纯手机版扫码登录接口，
路径名 `passport-tv-login` 只是历史命名，客户端标识是 android_hd。措辞已在本版统一改为
「bilimiao 同款 HD 客户端扫码登录」。

### 12.2 本版实现

1. `BiliAuth`：稳定 buvid（`XY` + 35 位大写，对齐 `generateBuvid`）、`uuid()`、统一
   `saveLoginInfo()` 解析 token_info / cookie_info（抽出 `bili_jct` 作 csrf、`DedeUserID` 兜底 mid）、
   `clear()`。三种登录方式共用。
2. `BiliRsa`：对齐 `RSAUtil.kt`，用于密码登录与短信登录的 `password` 字段。
3. `BiliAppApi` 登录段：QR 用稳定 `local_id` + 无横线 `login_session_id`；新增
   `x/passport-login/web/key`、`oauth2/login`、`sms/send`、`login/sms`；新增
   `x/v2/feed/index`、`x/v2/account/mine` 等 bilimiao 专有路径方法（未替换现有列表解析）。
4. `LoginActivity` 保留二维码页；`SpecialLoginActivity` 改为账号密码 / 短信登录页；
   删除 `activity_login_special.xml` 与 web Cookie 导入导出。
5. `NetWorkUtil.appHeaders()` 对齐 `MiaoHttp.buildRequest()`。
6. 去 web 残留：`signWBI` 短路、`/wbi/` → `/`、剔除 `w_rid/wts/web_location/dm_img*`、
   跳过 `CookiesApi.checkCookies()` 与旧版 Cookie 刷新链。
7. `BiliAppFallback` 默认严格模式；`wjbili_allow_web_fallback` 默认 false，仅排障时开启。

### 12.3 真机待验证

- 非 WBI 老路径（`x/player/playurl`、`x/web-interface/index/top/feed/rcmd`、
  `x/v2/reply/main` 等）在 2026 年是否仍全部可用；若个别接口返回 -412，可临时打开回落开关定位。
- 密码 / 短信登录可能触发极验二次验证（小屏无 WebView 极验组件），此时应改用二维码登录。
- `adb logcat -s wjbili-api` 检查请求路径与身份；`adb shell dumpsys meminfo` 对比 PSS。


---

## 13. 0.3.1：启动可靠性与取流容错

### 13.1 故障链

```
点视频 -> playurl 返回 HTML（风控/劫持）
       -> NetWorkUtil 重试 3 次后返回 code=-1000 errorJson
       -> PlayerApi.getVideo 直接 getJSONArray("durl") 抛 JSONException
       -> 某个协程未捕获异常 -> 全局 CoroutineScope 被取消（无 SupervisorJob）
       -> 之后从桌面点图标，SplashActivity 的跳转 launch 被静默丢弃
       -> 永远停在欢迎页；force-stop 重建进程后恢复
```

### 13.2 修复原则

启动路径**不允许**依赖任何可能失效的全局状态。bilimiao 模式启动阶段没有网络请求，
`goHome()` 直接在主线程完成；`resolveFirstActivity()` 对 `menu_sort` 中已删除的菜单项
逐个跳过，并对所有 `Throwable` 兜底到 `RecommendActivity`。非 bilimiao 模式的原版
Cookie 刷新链保留在 `legacyStartup()` 后台执行，但异常同样收敛。

`CenterThreadPool.run` 现在把业务异常收敛为 `Log.e(TAG, ...)`，并在调度失败时回退裸线程，
使全局 scope 不会因单个任务失败而失效。

### 13.3 登录态清理

设备从 0.1.0/0.2.0 升级后可能残留 `access_key` 但 `mid=0`。bilimiao 的 `createParams`
在此时不注入任何令牌；本版对齐该行为，并且未登录时不发送旧 web Cookie。这不删除用户数据，
重新扫码登录后 `mid` 写入即自动恢复完整登录态。

### 13.4 待真机确认

- 二次启动不再卡欢迎页（脚本已内置回归检查）。
- 点视频取流失败时是否显示「网络错误」而不是黑屏/崩溃。
- HTML 响应片段具体内容，用于判断是 B 站风控还是网络劫持；若是风控，后续可在同一
  `android_hd` 身份下增加备用 host/参数重试，不引入 web 身份。


---

## 14. 0.4.0：抽奖动态流（替换查询表单）

### 14.1 需求与判断

用户原话：「抽奖功能不是这样的，是类似动态的那种感觉」。
确认的方向是**抽奖动态流**：像刷动态一样一屏屏卡片，而不是输入 ID 查文本。

### 14.2 接口事实核查（2026-11-12，PC 侧带真实 android_hd 签名实测）

| 候选接口 | 结果 | 结论 |
|---|---|---|
| `lottery_svr/v1/lottery_svr/lottery_notice` 带真实动态 ID | `code=-9999` | 已废弃，不能做主链路 |
| `x/polymer/web-dynamic/v1/feed/all` 未登录 | `code=-101 账号未登录` | 需 access_key |
| `x/polymer/web-dynamic/v1/feed/all` 带 access_key | `code=0`，21 条，`has_more=true` | **可用，主数据源** |
| 同上，带完整 appkey 签名 | `code=0`，21 条 | 签名不破坏接口 |
| `dynamic_svr/v1/dynamic_svr/dynamic_new` | `code=4100000` | 需登录，已弃用 |
| `x/web-interface/search/type?search_type=dynamic` | HTTP 412 | 风控，不可用 |
| `x/polymer/web-dynamic/v1/feed/space` | HTTP 412 | 风控，不可用 |
| `x/polymer/web-dynamic/v1/feed/topic?topic_id=2976` | `code=0` 20 条，抽奖命中 0 | 非抽奖话题，不可用 |
| `feed/all?type=lottery` | 与 `all` 返回相同 21 条 | type 参数无效 |

补充：`lottery_notice` 被文档记为「动态抽奖详情」，但对
`business_id=1`、`1269750649510166532`、`1269743077512183833`
均返回 `-9999`，不是参数问题。

### 14.3 实现

1. `model/LotteryCard.java`：卡片数据 + JSON 序列化（本地缓存）。
2. `api/LotteryApi.java` 重写：
   - `loadPage(offset, pageBudget)` 连续扫多页 `feed/all`，显式补 `access_key`
     （0.3.1 起 `BiliAppSign` 在 `mid=0` 半损坏登录态下不注入 token，
     这里单独补上，不影响其他接口）。
   - `parseCard(item)` 从 `modules.module_author` / `module_dynamic` /
     `module_stat` / `orig` 提取作者、正文、配图、互动数；
     识别 `ADDITIONAL_TYPE_LOTTERY` 或抽奖关键词；
     正则解析奖品、开奖时间、状态。
   - 本地缓存 `wjbili_lottery_cache`（上限 60）、手动条目 `wjbili_lottery_manual`。
3. `adapter/LotteryCardAdapter.java` + `res/layout/cell_lottery.xml`：动态风格卡片。
4. `LotteryActivity` 重写为 RecyclerView + SwipeRefreshLayout：
   下拉刷新 / 上拉加载 / 三态筛选 / 点进详情 / `+` 加入（读剪贴板预填）/ 长按删除手动条目。
5. `LotteryDetailActivity` + `activity_lottery_detail.xml`：只读详情 + 打开原动态 + 复制链接。
6. Manifest label 改「抽奖动态」，新增详情 Activity；版本号 0.4.0。

### 14.4 已知边界

- 关注流抽奖密度低（5 页 101 条 → 2 条），无公开抽奖广场接口，
  故不做假数据；靠 6 页扫描 + 本地缓存累积 + 手动加入保证「有内容」。
- 奖品 / 开奖时间来自正文解析，非官方结构化字段，以原动态为准。
- 未登录时 `feed/all` 返回 `-101`，界面提示登录并保留本地缓存。
- 真机待验证：`feed/all` 在真机网络环境下是否被风控返回 HTML；
  若发生，界面会显示明确错误并保留缓存，不会卡死。
