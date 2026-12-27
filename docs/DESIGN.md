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

## 15. 0.5.0：界面焕新（统一设计规范）

### 15.1 目标
不改业务逻辑、不增依赖、不增位图资源，只做视觉与交互层级优化；
沿用 480x640 小方屏与 512MB 内存约束，所有新 drawable 均为 shape / ripple / vector。

### 15.2 设计规范（`res/values`）
- `colors.xml`：三层深色（`bg #0E1015` → `surface #171B23` → `surface_high #222836`）
  + 描边 `stroke #2A3140` + 三级文字（`text_primary/text_body/text_secondary/text_tertiary`）
  + 品牌强调色 `pink #FB7299`（替换原来的 `#FBFB8787` 偏珊瑚色）。
- `dimens.xml`：卡片圆角 `card_round` 6dp → 12dp，页面留白 6dp → 8dp，新增 `card_outline=1dp`、`touch_min=44dp`。
- `styles.xml`：`CardStyle` 统一为 surface + 12dp 圆角 + 1dp 描边 + 粉色 ripple；
  `ButtonStyle` 改为 B 站粉实心、白字加粗、44dp 最小高度；新增 `ButtonStyle.Secondary`（浮起底 + 粉字）。
- `themes.xml`：`colorPrimary/colorSecondary/colorControlActivated` 全部改为 pink，
  窗口底改为纵向渐变 `bg_window`；播放器 `Theme.NoSwipe` 保持纯黑。
- 新增公共 drawable：`bg_window / bg_segment / bg_tab_selected / bg_tab_normal / bg_icon_tile(_active) /
  bg_circle_soft / bg_circle_surface / bg_badge_running / bg_badge_done / bg_prize_box /
  bg_btn_primary / bg_btn_secondary / bg_duration / bg_count_badge / icon_gift`；
  重做 `background_card / background_card_borderless / background_searchbar / background_searchhistory /
  background_edittext(_setting) / background_follow_btn / background_interaction_choice`。

### 15.3 页面改动
1. **全局顶栏**（`_check/refresh_topbar_v050.py` 幂等批量处理 31 个布局）：
   标题 44dp 高 / 15sp 加粗主色 / 图标间距 6dp；时钟 13sp 次级色并垂直居中；`arrow_back` 11dp → 14dp。
2. **视频卡片** `cell_video_list.xml`：ConstraintLayout 重排，封面 16:9 圆角 8dp，
   标题 13sp 行距 1.12，播放量图标粉色点缀、UP 名次级色；`VideoCardHolder` 修复复用时不还原可见性的 bug。
3. **菜单页** `MenuActivity`：MaterialButton 列表 → 卡片式菜单项（图标底座 + 标题 + 右箭头），
   当前页面粉色高亮，消息未读数改为右侧粉色角标，顶部新增「品牌名 + 版本 + 登录态」头部。
4. **视频详情** `fragment_video_info.xml`：封面圆角 4dp → 10dp 且加时长胶囊；
   标题 15sp 加粗；播放/弹幕/时间/BV 号/标签/简介收进同一张数据卡；
   「播放」为主按钮，「稍后再看 / 缓存 / 转发」为次按钮。
5. **抽奖动态流**：分段式胶囊筛选（选中粉底白字加粗）；卡片 14dp 圆角 + 状态胶囊徽标 +
   浅粉奖品信息块 + 圆角配图；详情页改为带返回箭头的标题栏 + 粉色主按钮 / 次级按钮。
6. **搜索 / 登录 / 设置 / 对话框**：搜索框 44dp 胶囊 + 粉色搜索图标；二维码白卡 16dp 圆角；
   账号登录输入框 44dp、登录按钮粉底白字；设置分组标题粉色小字、开关/单选/输入行 44dp；
   对话框去掉 alpha 叠层改为 18sp 标题 + 卡片正文 + 粉色确认按钮。
7. 版本号 `versionCode 6 / versionName 0.5.0-wjbili`。

### 15.4 验证边界
- 已通过 `clean assembleRelease` 资源链接、Java 编译与 R8 混淆；
- 未连接真机，未做实机截图回归；真机验收时重点看长标题、深色卡片描边与 44dp 触控高度。


---

## 16. 0.6.0：双版本（simple / complex）+ 自动抽奖 + 登录修复

### 16.1 版本拆分

- `flavorDimensions "edition"`，两个 flavor：
  - `simple`：沿用 `applicationId com.RobinNotBad.BiliClient`、versionName `0.6.e`、应用名「哔哩终端」；
  - `complex`：`applicationIdSuffix ".complex"`、versionCode 8、versionName `0.6.f`、应用名「哔哩终端·全功能」。
- 主源码不再挂在 `main.java.srcDirs`，由各 flavor 显式并入：
  - simple：`src/main/java` + `src/simple/java`（排除 `GeetestUtil.java`）；
  - complex：`build/generated/complexJava`，由 `prepareComplexJava`（Sync 任务）把 `src/complex/java` 的同名类顶替 `src/main/java` 后再交给 javac，避免「类重复」。
- complex 额外依赖：`:DanmakuFlameMaster`、`:brotlij`、`protobuf-javalite:3.21.12`；`libbrotli.so`、`libndkbitmap.so`（armeabi-v7a）放在 `src/complex/jniLibs`。
- 两个子模块从 0.1.0（428f856）恢复，重写 `namespace` 与 `compileSdk 33 / minSdk 21`。
- Manifest：`FileProvider` authority 改为 `${applicationId}.FileProvider`；`PlayerApi` 与 `DataMigrationActivity` 里硬编码 authority 同步改为 `getPackageName() + ".FileProvider"`；启动页 label 改用 `@string/app_name`。
- proguard 增加 keep：`com.netease.hearttouch.brotlij.**`、`master.flame.danmaku.**`、`com.google.protobuf.**`。

### 16.2 版本差异桥 `FlavorExtras`

- `COMPLEX`：simple 为 false，complex 为 true。
- `registerMenuEntries`：complex 在菜单里插入 入站必刷 / 直播 / 动态 并配图标；simple 保持 0.5.0 的 7 项（+ 退出）。
- `insertDefaultOrder` / `filterGuestMenu`：默认排序插入 dynamic / live / precious；未登录时去掉 dynamic。
- `onAppInit`：complex 在启动时后台检查动态未读（写 `DYNAMIC_UPDATE_NUM`）与检查更新（受 `AUTO_CHECK_UPDATE_ENABLE` 控制）。
- 复杂版覆盖 main 的类（13 个）：BaseActivity、PlayerActivity、SearchActivity、SettingMainActivity、SettingMenuActivity、SettingTerminalPlayerActivity、SettingLaboratoryActivity、UserInfoActivity、MySpaceActivity、VideoInfoFragment、AppInfoApi、BangumiApi、TerminalContext。
  - `TerminalContext` 恢复 `enterLiveDetailPage` / `fetchLiveInfo` / `getLiveInfoByRoomId` 与 `LiveInfo` 缓存键；
  - `AppInfoApi` 恢复 0.1.0 的公告、更新检查与启动检查；
  - `BangumiApi` 补回 `getFollowingList`（追番列表）；
  - `SettingLaboratoryActivity` 补回「新版弹幕获取方式」开关；
  - `SettingMenuActivity` 补回 `menu_live`；`SettingMainActivity` 补回 检查更新 / 自动检查更新 / 公告 / 重看教程 四项。
- 复杂版恢复的专属页面：直播（FollowLive / LiveInfo / RecommendLive / LiveCardAdapter / LiveApi / DanmakuApi）、播放器弹幕（PlayerDanmuClientListener / ProtobufParser / DmSegMobileReply 等）、动态（DynamicActivity / DynamicInfo* / SendDynamicActivity / DynamicAdapter* / UserDynamicFragment）、追番 / 创作中心 / 大会员 / 公告 / 教程 / 首次引导 / 入站必刷。

### 16.3 自动抽奖（无界面）

- 删除：`LotteryActivity`、`LotteryDetailActivity`、`LotteryCardAdapter` 及三个布局；`MenuActivity` 移除 `lottery` 项与图标。
- `LotteryApi` 精简为纯扫描（关注流 `feed/all` 3 页 + `parseCard`）。
- 新增 `AutoLotteryApi`：关注 / 评论走 App 签名（`x/relation/modify`、`x/v2/reply/add` type=17），点赞 / 转发走 Web Cookie + CSRF（`x/dynamic/feed/dyn/thumb`、`x/dynamic/feed/create/dyn`，失败回落 vc 接口）。
- 新增 `AutoLotteryManager`：
  - 开关 `wjbili_auto_lottery`（默认开）、评论模板 `wjbili_auto_lottery_comment`（默认「参与抽奖」）；
  - 启动时 `triggerIfNeeded()`，上次执行 2 小时内不重复；`runNow()` / `resetHistory()` / `historySize()` 供设置页与调试使用；
  - 去重表 `wjbili_auto_lottery_done`（上限 300）、每日计数（上限 20 条）、动作间隔 1.2 秒；
  - 正文动作解析顺序 关注 → 点赞 → 转发 → 评论，剔除「无需 / 不用 / 不必 / 不需要 / 免 + 动作」和「已 + 动作」；无明确动作的动态记入去重表并跳过。
- `SettingLaboratoryActivity` 新增「自动抽奖」分组：开关 + 自动评论内容输入框。

### 16.4 账号密码登录修复

- 补齐 -105 极验：`assets/geetest-validator` 静态页 + `GeetestActivity`（WebView + JsBridge，返回 RESULT_CHALLENGE / VALIDATE / SECCODE）。
- `BiliAppApi.passwordLogin(u, p, captcha)` 带 `gee_type=10` 与 `gee_challenge / gee_seccode / gee_validate / recaptcha_token`；`LoginApi.loginByPassword` 解析 -105 的 `data.url` 参数并回调 `need_captcha`；`SpecialLoginActivity` 用 `ActivityResultLauncher` 拉起极验，验证后用 `gee_validate / gee_seccode` 重试一次。
- `LoginApi.normalize` 增加中文错误提示（-629 / -400 / -404 / -105 / -652 / -653）与 `tmp_token` 二次验证提示（引导改用扫码 / 短信登录）。

### 16.5 构建与验证

- `gradlew.bat assembleSimpleRelease assembleComplexRelease`：BUILD SUCCESSFUL。
- 产物：`dist/wjbili-0.6.e-simple-release.apk`（5.64MB，versionCode 7，0.6.e）、`dist/wjbili-0.6.f-complex-release.apk`（6.35MB，versionCode 8，0.6.f，包名 `.complex`）。
- aapt2 校验：应用名分别为「哔哩终端」「哔哩终端·全功能」；dex 中两版均无 `LotteryActivity`，均有 `AutoLotteryManager`、`GeetestActivity`；复杂版独有 `LiveInfoActivity`、`DynamicActivity`、`TutorialActivity` 与 `libbrotli.so` / `libndkbitmap.so`。
- 真机未连接：登录、自动抽奖写接口、直播弹幕播放未做真机回归。


---

## 17. UI/UX Pro Max 升级（0.6.e / 0.6.f，2026-12-26）

以 `ui-ux-pro-max` 技能为规则来源，对 0.5.0 深色设计系统做对比度、触控、无障碍、排版、状态与动效的二次校准。版本名保持 `0.6.e` / `0.6.f`，`versionCode` 提升为 9 / 10，两版均可直接覆盖旧 0.6 安装。

### 17.1 技能结果的取舍

- 技能 `--design-system` 默认输出偏 Web/浅色方案（Feature-Rich Showcase 模式、Hero/CTA 区块、Google Fonts Inter）。本项目是 480×640 手表深色客户端，不照搬版式与外链字体，只落地其中**可验证的通用规则**：正文对比度 ≥ 4.5:1、控件边界 ≥ 3:1、触控 ≥ 48dp、同色系加深保证白字可读、状态动效 120–240ms、错峰 30–50ms、尊重 reduced-motion、图标按钮必须有可访问名称、装饰图标移出无障碍树、空状态必须“解释 + 下一步动作”。
- 技能建议的 primary `#E11D48` 与 B 站粉 `#FB7299` 色相不同，未替换品牌色；改为保留 `pink #FB7299` 作深底上的强调色，新增同色相加深的 `pink_deep #C63C68` 专用于“粉底白字”。
- 未生成 `design-system/<slug>/MASTER.md`：技能输出与本项目既定深色令牌不一致，按“未验证不持久化”处理，真实令牌以 §17.2 与本文件为准；字体沿用系统 sans-serif。

### 17.2 设计令牌

| 类别 | 位置 | 内容 |
|---|---|---|
| 颜色 | `res/values/colors.xml` | `text_tertiary #8C96A8`（surface_high 4.94:1 / bg 6.38:1）；`stroke_control #6E7A90`（对 surface_high 3.40:1）；`stroke_focus #FB7299`；`pink_deep #C63C68`（白字 4.94:1）/ `pink_deep_pressed #A92F57`（白字 6.50:1）；`error #FF8A8A`（对 bg 8.39:1）；`text_disabled #5C6678` |
| 粉底白字替换 | `selector_btn_primary`、`bg_btn_primary`、`bg_count_badge`、`bg_badge_running`、`bg_icon_tile_active`、`bg_tab_selected`、`background_follow_btn`、`background_interaction_choice` | 全部由 `pink/pink_dark` 改为 `pink_deep/pink_deep_pressed`，解决旧白字 2.64:1 不达标 |
| 描边 | `background_edittext`、`background_searchbar`、`background_edittext_setting` | 描边改 `stroke_control` 1dp；搜索框圆角 23→24dp 对齐 48dp 高 |
| 尺寸 | `res/values/dimens.xml` | `topbar_height`/`touch_min` 44→48dp；新增 `space_1..5`（4/8/12/16/24dp）、`field_height/button_height 48dp`、`icon_sm/md/lg`、`empty_state_padding 24dp` |
| 排版 | `res/values/styles.xml` | `TextAppearance.Bili.{PageTitle 16sp bold, RowTitle 15sp bold, SectionLabel 12sp pink, Body 14sp text_body, Helper 12sp, FieldLabel, FieldError, Empty, Caption}`；`FieldStyle`（带 `importantForAutofill`、`imeOptions`、48dp 高、描边）；`ButtonStyle` 改 48dp/inset 0；新增 `ButtonStyle.Text` |
| 主题 | `res/values/themes.xml` | 默认 `android:textColor` 由 `textwhite` 归一为 `text_primary`；补 `colorOnSurfaceVariant`、`colorError`、`colorOnError` |
| 动效 | `res/values/motion.xml` + `util/MotionUtil.java` | `motion_press 120ms` / `short 180ms` / `medium 240ms` / `entry_stagger 30ms` / `entry_max_items 8`；`MotionUtil.isReducedMotion()` 读 `Settings.Global.ANIMATOR_DURATION_SCALE`；`staggerIn()` 淡入 + 12dp 上移 + DecelerateInterpolator |
| 图标 | `res/drawable/icon_*.xml` | 新增 `icon_eye` / `icon_eye_off`（密码显隐）、`icon_close`、`icon_empty_message`（48dp 空状态，`#8C96A8`） |

### 17.3 页面改造

- **账号密码登录（`activity_account_login.xml` + `SpecialLoginActivity` 重写）**：固定字段标签（`labelFor`）；密码框内嵌 48dp 眼睛按钮（`applySecretVisibility` / `applySecretPadding` 处理右内边距与光标）；`accountError` / `secretError` / `formError` 三级错误（`accessibilityLiveRegion` + `announceForAccessibility`），输入变化即清除；短信模式 60 秒 `CountDownTimer` 倒计时（切回密码模式倒计时不丢，`onDestroy` 取消）；`runAsync(task, tag, loadingText, loginAction, handler)` 统一忙碌态：登录键/发送键内文案（登录中… / 发送中…）+ 禁用 + alpha；`setConfirmLoading`、`updateSendCodeState` 分别管理两个按钮；IME `actionDone` 直接提交；保留极验 `-105` 自动重试链路与错误中文提示。
- **二维码登录（`fragment_qr_login.xml`）**：入口改为“账号密码 / 短信登录”（粉色加粗），行高 48dp；`scanStat` 14sp + 实时播报；新增协议说明 `qrPrivacy`；二维码 `contentDescription` 说明可点击切换大小。
- **菜单（`MenuActivity`）**：`buildHeader` 副标题 12sp，未登录文案改为“选择「登录」可扫码或账号登录”；卡片底距 8dp、内边距 12/8；当前页卡片加 `stroke_focus` 1dp 描边；图标与箭头 `importantForAccessibility=no`；`layout.post` 触发 `MotionUtil.staggerIn`。
- **搜索（`activity_search.xml` + `SearchActivity` 两版同步）**：`search` 由 35dp 透明 View 改为 48dp `ImageButton`（`contentDescription="搜索"`、`app:tint=pink`）；`keywordInput` 高 48dp、`paddingEnd 52dp`、`actionSearch`（Java 同步识别 `IME_ACTION_SEARCH`）；新增 `history_empty` 引导卡；`setHistoryVisible(boolean)` 统一管理列表/空态（初始读取历史后刷新一次）；`onScrolled` 增加 reduced-motion 分支与延迟隐藏状态检查，动画时长取 `motion_short_ms`。
- **播放器（`activity_player.xml` 与 `complex/res/layout/activity_player_complex.xml`）**：15 个 `ImageButton` 全部 48dp（底部 5 个为 44×48dp，因 240dp 窄屏宽度约束）+ 内边距保持原图标视觉尺寸 + `contentDescription`；无 id 的加载圈 `circle` 标记装饰。
- **空/载/错**：`fragment_simple_refresh.xml` / `fragment_simple_list.xml` 的 `emptyTip` 改用 `TextAppearance.Bili.Empty` + `app:drawableTopCompat="@drawable/icon_empty_message"` + `accessibilityLiveRegion="polite"`，文案含下一步提示；`loading` 图补 `contentDescription="加载中"`；`RefreshListFragment.loadFail()` 提示改为“加载失败，请检查网络后下拉重试”。
- **视频详情（`fragment_video_info.xml`）**：`layout_like/coin/fav` 权重 0.3→1、加 `selectableItemBackgroundBorderless` 与 clickable/focusable；图标 `importantForAccessibility=no`；`collectionText` 与 `play` 的 `minHeight` 升 48dp。
- **消息 / 我的 / 设置 / 私信 / 文章尾部**：消息 5 卡 `match_parent→wrap_content` + `marginVertical 4dp` + 内层 `minHeight 48dp`，文字 12→14sp、`#fff→text_primary`；分组分隔线改透明；“私信列表”标题 15sp bold；`cell_setting_switch/choose/input`、`cell_goto`、`cell_user_info` 按钮、`activity_private_msg` 发送键统一 48dp；`cell_choose` 项 48dp/15sp；`cell_article_end` 三列等分、按钮 48dp + 读屏名；`cell_video_list` 辅助字号 11→12sp；`activity_setting_main` 修正 `35sp` 高度笔误；`activity_simple_viewpager` 遮罩 `#6000` → `@color/scrim`。
- **启动（`activity_splash.xml` + `SplashActivity`）**：欢迎语 24sp bold / 行距 1.25，底部 `splashVersion` 显示 `v{version} · 简单版|全功能版`；reduced-motion 时跳过打字机；`onDestroy` 取消 `Timer`。
- **顶栏**：所有布局中 `pageName` / `timeText` 的 `44dp` 改为 `@dimen/topbar_height`，标题 15→16sp（详见本节构建验证的统计）。

### 17.4 无障碍批量处理

- 遍历 `main/res/layout` 与 `complex/res/layout` 全部元素：
  - `ImageView` 且 `id` 以 `_go` / `_icon` / `Icon` 结尾或 `src` 为 `arrow*`、且无说明 → `importantForAccessibility="no"`（81 处）；
  - `loading` 图 → `contentDescription="加载中"`（3 处）；
  - 头像等旁边已有姓名文字的图片（`userAvatar`、`activity_setting_about` 七个头像、`fragment_media_info.icon`、播放器 `circle`）→ 装饰标记；复杂版 `activity_live_info.img_cover` 补“直播封面”。
- 触控审计剩余项均为 `layout_width="0dp"` + `weight` 的等分按钮（实际宽度由父容器分配，≥48dp）。

### 17.5 构建、产物与验证

- 构建：`gradlew.bat clean assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 3m 18s**（173 tasks）。
- 产物（`dist/`）：
  - `wjbili-0.6.e-simple-release.apk`：5,659,898 B，versionCode 9，versionName 0.6.e，`com.RobinNotBad.BiliClient`，label 哔哩终端，md5 `ae11dba9ff695ae817612dc9d56ba1a6`；
  - `wjbili-0.6.f-complex-release.apk`：6,373,190 B，versionCode 10，versionName 0.6.f，`com.RobinNotBad.BiliClient.complex`，label 哔哩终端·全功能，md5 `1c6204b5cc2c08ef03300ac9bb7ad31b`。
- apksigner：两版 v1+v2 验签通过（debug keystore，SHA-256 `8d8168ad…cf7d`）。
- aapt2 `dump resources`：`color/pink_deep`、`color/pink_deep_pressed`、`color/stroke_control`、`drawable/icon_eye`、`drawable/icon_eye_off`、`drawable/icon_empty_message`、`style/TextAppearance.Bili.Empty` 均存在。
- dex 扫描：两版均含 `AutoLotteryManager`、`GeetestActivity`、`SpecialLoginActivity`、`MotionUtil` 与新控件 id 字符串（`toggleSecret`、`sendCodeText`、`confirmText`、`accountError`、`secretError`、`formError`、`history_empty`、`qrPrivacy`）；均无 `LotteryActivity`；复杂版独有 `LiveInfoActivity`、`DynamicActivity` 及 `libbrotli.so`、`libndkbitmap.so`，简单版无这两个 .so；两版均有 `assets/geetest-validator/index.html`。
- 构建注意：AGP 7.4 在改动资源后增量 `merge*ReleaseResources` 会抛 `Unable to locate resourceFile (...m3_sys_motion_easing_linear.xml)`，处理方式为删除 `app/build/intermediates/merged-not-compiled-resources` 或执行 `clean` 后再构建。
- 未做项：开发机无 adb 设备，本轮未做真机安装、截图与点击回归；`activity_player` 底部 5 键为 44×48dp（受 240dp 最小屏宽约束）；复杂版直播/动态等 0.1.0 页面只做了顶栏、装饰图标与通用尺寸批量处理，未逐页重排。


---

## 18. 最轻量版改造（0.6.e / 0.6.f，2026-12-26）

目标：把 0.6.e 做成体积最小的「最轻量版」，0.6.f 保留全功能并同步受益于构建瘦身。版本名仍为 `0.6.e` / `0.6.f`，`versionCode` 升到 11 / 12。

### 18.1 方案取舍

| 项 | 0.6.e 最轻量版 | 0.6.f 全功能版 |
|---|---|---|
| 内置播放器（ijkplayer） | **不打包**：`simpleCompileOnly :ijkplayer-java` 仅编译，`jniLibs=[]`；R8 按 `BuildConfig.BUILTIN_PLAYER=false` 裁掉 `PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity` 与 `tv.danmaku.ijk`；`src/simple/AndroidManifest.xml` 用 `tools:node="remove"` 移除组件 | 保留内置播放器、直播/弹幕、动态等全部模块；`complexImplementation` 引入 ijk / DanmakuFlameMaster / brotlij / protobuf-javalite |
| 在线播放链路 | 后台线程取 MP4 直链 → `ACTION_VIEW` 外置播放器（设置「播放器选择」保留凉腕 / 小电视专用 Intent，默认取系统默认播放器）；失败弹窗提示装外置播放器或改用 0.6.f | 外置分支同样修复；内置播放器保留为回退 |
| 设置页 | 隐藏「内置播放器设置」；播放器选择列表隐藏内置播放器卡片，历史 `terminalPlayer` 视为未选择 | 不变 |
| 版本标识 | `FlavorExtras.editionName()` 返回「最轻量版」，启动页显示 `v0.6.e · 最轻量版` | 「全功能版」 |

### 18.2 关键修复：外置播放此前不可用

旧 `PlayerApi.startGettingUrl` 的外置播放分支直接点击回调（主线程）中同步调用 `BiliAppApi.getMp4Url`，Android 抛 `NetworkOnMainThreadException` 后被 catch 并回落到内置播放器，所以外置播放器实际从未生效。本次在 `PlayerApi` 新增 `fetchAndLaunchExternal / resolveExternalUrl / launchExternalPlayer / onExternalPlayerFailed`：

- 统一在 `CenterThreadPool` 后台线程解析播放地址（`getMp4Url` 或 `getVideo` / `getBangumi`，包含 `playerData` 直链与本地文件分支）；
- 解析成功后主线程 `startActivity(Intent)`（专用 Intent 或通用 `ACTION_VIEW`，按文件扩展名设 MIME）；
- 解析失败或没有可用播放器时 `MsgUtil.showDialog("无法播放", ...)` 给出明确提示；
- 修复了 `getBangumi` 在简单版调用时 `qn` 未初始化问题（默认取偏好 `qn`，否则 `DEFAULT_QN`）；
- 本地视频（`TYPE_LOCAL`）在简单版同样交给外置播放器，不再依赖内置播放器。

### 18.3 R8 与打包瘦身

- 移除 `-keep class com.RobinNotBad.BiliClient.** {*;}`，不再整包 keep；精简 keep 规则：Fragment 公共无参构造、`ui.widget` 自定义 View 构造、Glide `GeneratedAppGlideModuleImpl` / `CustomGlideModule`、EventBus `@Subscribe`、Parcelable `CREATOR`、`@JavascriptInterface`、`java.io.Serializable` 字段/方法、枚举 `values/valueOf`、aapt 生成的清单组件/布局类；原生库包（ijk / Danmaku / brotli / protobuf）保留 keep 供复杂版 JNI；`-dontwarn tv.danmaku.ijk.media.**`。
- `-keepattributes` 去掉 `SourceFile,LineNumberTable`；`packagingOptions` 排除 `META-INF/*.version`、`META-INF/CHANGES`、`META-INF/README`、`DebugProbesKt.bin`。
- Gradle `sourceSets` 中 main 的 `jniLibs.srcDirs=[]`、`java.srcDirs=[]` 避免把 main 源码/iOS 库混入；simple 排除 `GeetestUtil`，complex 使用 `build/generated/complexJava` 恢复的 0.2.0 模块源码。

### 18.4 资源精简

- 极验验证页 `assets/geetest-validator/index.html` 去 jQuery：4 处 `$()` 调用改为 `document.getElementById` / `addEventListener`，删除 `js/jquery.js`（APK 内 80,567 B）。
- 5 张大 PNG 转 WebP（quality 85、method 6，保留透明通道）：`icon` 81,034→10,764 B、`mtvplayer` 48,066→6,212 B、`aliangplayer` 15,040→4,402 B、`akari` 24,749→5,784 B、`akari_noround` 25,174→4,472 B（源文件已删除，备份在 `_check/lite_backup/`）；`loading_2233*.png` 压缩收益 < 3 KB，保持 PNG。

### 18.5 构建、产物与验证

- 构建：`gradlew.bat clean assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 4m 12s**（174 tasks，日志 `_check/build_0.6ef_lite2.log`）。
- 产物（`dist/`）：
  - `wjbili-0.6.e-simple-release.apk`：**2,853,127 B（2.85 MB）**，vc 11，`0.6.e`，`com.RobinNotBad.BiliClient`，label 哔哩终端，md5 `0078345306091c6c6fad872724cf89d0`；较旧版 5,659,898 B 减少 2,806,771 B（−49.6%）；
  - `wjbili-0.6.f-complex-release.apk`：**5,973,148 B（5.97 MB）**，vc 12，`0.6.f`，`com.RobinNotBad.BiliClient.complex`，label 哔哩终端·全功能，md5 `6d2411c025604f2067c69cb0cce16509`；较旧版 6,373,190 B 减少 400,042 B（−6.3%）。
- 体积构成（压缩后 / 解压后）：simple 无任何 `.so`，dex 约 1.27 MB / 2.72 MB、arsc 636 KB、res xml 约 346 KB / 999 KB、图片约 255 KB（PNG 182 KB + WebP 73 KB）、assets 约 16 KB；complex 保留 5 个 `.so`（约 2.6 MB），dex 约 1.61 MB / 3.59 MB。
- 清单/校验：aapt2 显示 simple 仅 63 个 activity（`PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity` / `LiveInfoActivity` / `DynamicActivity` 均不存在，`GeetestActivity` / `SpecialLoginActivity` 保留）；complex 79 个 activity 全部存在；两版 minSdk 21 / targetSdk 26，apksigner v1+v2 验签通过（debug 证书 SHA-256 `8d8168ad…cf7d`）。
- 混淆审计：simple dex 无 `tv/danmaku/ijk`、无 `PlayerActivity` 类引用（仅外置播放器包名字符串 `com.xinxiangshicheng…` 在 arsc 中）；`GeetestActivity$JsBridge.postMessage/close`、`BaseActivity.onEvent(SnackEvent)`、`GeneratedAppGlideModuleImpl`、60 个 `CREATOR`、Serializable 模型字段名均在 seeds 中确认保留；APK 内无 jQuery 资产。
- 风险与未做项：本机无 adb 设备，未做真机安装/播放回归；0.6.e 不再内置解码器，在线播放依赖外置播放器（凉腕 / 小电视 / 系统播放器任选其一），这是最轻量的核心取舍；WebP 图标在 Android 5.0+ 均支持。

---

## 19. 0.6.e 补回自带轻量播放器（系统 MediaPlayer，2026-12-26）

> §18 记录的是上一轮「0.6.e 不含内置播放器」的状态；用户反馈没有播放器无法直接使用，本节覆盖 0.6.e 的播放链路。0.6.f 仍保留完整 ijk 播放器，不变。

目标：0.6.e 继续保持「无 ijk、无 `.so`」的极限体积，同时自带一个基于 **Android 系统 `MediaPlayer` + `SurfaceView`** 的轻量播放器，不新增任何依赖或原生库。

### 19.1 实现

- **新增 `LitePlayerActivity`**（`app/src/main/java/com/RobinNotBad/BiliClient/activity/player/LitePlayerActivity.java`）：纯 Java，零原生库、零新增依赖；仅 `simple` 清单声明，`complex` 经 R8 裁掉（complex 清单与 dex 均无该类）。
- **新增布局 `activity_lite_player.xml`**：全屏 `SurfaceView` + 覆盖控制层（顶栏返回/标题、底部时间/进度条/±10 秒/播放暂停/旋转、中间大播放键、loading、音频模式面板、错误面板）。层级顺序 `surface → audio_panel → controls → loading → center_play → error_panel`。
- **播放能力**：
  - 全屏沉浸 + 常亮（§19.3 起仅在准备/播放时保持常亮，暂停、错误、退出自动熄屏）；按 `player_autolandscape` / `ui_landscape` 初始化横竖屏，`dev_player_rotate_software` 时强制竖屏；`onConfigurationChanged` 不重建 Activity；
  - 点击画面显隐控制层（3.5 秒自动隐藏，暂停时不隐藏）；播放/暂停、拖动进度、±10 秒、旋转按钮、中间大播放键、时间/缓冲进度；
  - 在线源 `MediaPlayer.setDataSource(this, Uri.parse(url), headers)`，携带 `Referer: https://www.bilibili.com/`、已登录 Cookie 与 Web UA；本地支持路径与 `content://`；
  - 续播：优先 `resumePositionMs`，否则在 `player_from_last=true` 时用 `playerData.progress`（毫秒）并 Toast「已从上次的位置播放」；循环读 `player_loop`；
  - 纯音频：`audio_only` extra、本地 `.m4a` 或 `player_audio_only` 偏好；音频模式不依赖 Surface，可后台播放；
  - 视频按原始宽高比 fit-center 调整 `SurfaceView` 的 `FrameLayout.LayoutParams`；
  - 退出时把播放位置写入 `RESULT_OK`；在线视频满足 `aid>0 && cid>0 && mid!=0` 且位置 >0 时，后台调用一次 `HistoryApi.reportHistory(aid, cid, posMs/1000)`；
  - 错误面板显示错误码并给出「重试 / 退出」，提示可改用凉腕 / 小电视外置播放器；支持 `KEYCODE_MEDIA_PLAY_PAUSE` / `HEADSETHOOK`；§19.3 起 15 秒准备超时、在线重试重新取流、`onBackPressed()` 遵守 `back_disable`；
  - 生命周期：`onPause` 且未开 `player_background` 时暂停；`surfaceDestroyed` 保存位置并释放；重建时按 `startPausedOnPrepare` 恢复后决定是否继续播；§19.3 起增加退出标记防异步回调拉起播放器，并保证进度只上报一次。
- **`PlayerApi` 简单版分流**：
  - `startGettingUrl`：设置 `player` 为 `mtvPlayer` / `aliangPlayer` 时仍走 `fetchAndLaunchExternal`（凉腕 / 小电视专用 Intent 或 `ACTION_VIEW`）；否则走 `fetchAndLaunchLite`（`CenterThreadPool` 后台取流，成功主线程启动 `LitePlayerActivity`，失败 `MsgUtil.showDialog`）；
  - `jumpToPlayer`：非凉腕 / 小电视时返回 `LitePlayerActivity` Intent（本地 `.m4a` 额外带 `audio_only=true`）；
  - `onExternalPlayerFailed`：简单版失败文案改为提示装外置播放器或到设置改用「自带轻量播放器」；
  - 简单版本地视频与番剧分支同样自动走轻量播放器。
- **设置页 `SettingPlayerChooseActivity`**：简单版不再隐藏内置卡片，改名为「轻量播放器」、副标题「自带播放器 · 系统硬解，无需安装其他应用」，默认选中（`player` 为 `null` / `terminalPlayer` 时）；凉腕 / 小电视仍可选；长按仍只在复杂版进入 `SettingTerminalPlayerActivity`。§19.3 起简单版主设置页也显示「轻量播放器设置」入口，进入同一 Activity，按 `BuildConfig.BUILTIN_PLAYER` 只列轻量播放器实际读取的 5 项。
- **清单（§19.1 原记录）**：`app/src/simple/AndroidManifest.xml` 移除 `PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity`，新增 `LitePlayerActivity`（`configChanges="orientation|screenSize|keyboardHidden"`、`exported=false`、`label="轻量播放器"`、`theme="@style/Theme.NoSwipe"`）；`app/build.gradle` simple flavor `versionCode` 11 → 12。§19.3 已改为保留 `SettingTerminalPlayerActivity`，versionCode 12 → 13。
- **已知局限**：无弹幕、字幕、清晰度切换、分 P 切换；`player_background` 对视频在 Surface 销毁后仍会停（音频模式可后台）；解码依赖系统 `MediaPlayer`（B 站 `fnval=1` MP4 H.264/AAC 预期可用）。

### 19.2 构建、产物与验证

> 19.2 记录上一轮 vc12 产物（历史基线）；当前交付以 19.3（vc13）为准。§18 的「0.6.e 不含内置播放器」同样是历史记录。

- 构建：`gradlew.bat clean assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 5m 41s**（日志 `_check/build_0.6ef_liteplayer.log`）。
- 产物（`dist/`）：
  - `wjbili-0.6.e-simple-release.apk`：**2,863,147 B（2.86 MB）**，vc 12，`0.6.e`，`com.RobinNotBad.BiliClient`，label 哔哩终端，md5 `038d728fd69ac22e99df426a122317f1`；无任何 `.so`；较上一版（2,853,127 B）仅 +10,020 B。
  - `wjbili-0.6.f-complex-release.apk`：**5,976,298 B（5.98 MB）**，vc 12，`0.6.f`，`com.RobinNotBad.BiliClient.complex`，label 哔哩终端·全功能，md5 `7ad771a5f17a42321d4cf3f7f31685c1`；保留 5 个 `.so`（ijk + brotli + ndkbitmap）；较上一版（5,973,148 B）+3,150 B。
- 清单/校验：aapt2 badging 两版均 minSdk 21 / targetSdk 26、versionCode 12、versionName 0.6.e / 0.6.f；apksigner v1+v2 验签通过（debug 证书 SHA-256 `8d8168ad…cf7d`）。
  - simple：64 个 activity（新增 `LitePlayerActivity`；`PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity` 不存在）；dex 中 `LitePlayerActivity` 3 次、`tv/danmaku/ijk` 0 次；保留 `layout/activity_lite_player`。
  - complex：79 个 activity；manifest 与 dex 均无 `LitePlayerActivity`；dex 中 `tv/danmaku/ijk` 59 次；`resources.arsc` 仍按字符串池保留 `layout/activity_lite_player`（约 3 KB，R8 资源收缩未清掉，无功能影响）。
- R8 审计：`mapping.txt` 只记录被改名/内联的方法，未列出的方法名保持原样；用 dexdump 解析 simple dex 确认 `LitePlayerActivity` 的 `attachBaseContext`、`onCreate`、`onPause`、`onResume`、`onDestroy`、`finish`、`onKeyDown`、`onWindowFocusChanged`、`onConfigurationChanged`、`surfaceCreated`、`surfaceChanged`、`surfaceDestroyed`、`onPrepared`、`onCompletion`、`onError` 等均原样保留（`usage.txt` 只删了可内联常量）。
- 风险与未做项：开发机无 adb 设备，未做真机安装、点击与播放回归；系统 `MediaPlayer` 对部分编码/流媒体支持因 ROM 而异，遇到不支持格式时错误面板会提示重试或改用外置播放器；轻量播放器不含弹幕/字幕/清晰度/分 P 能力，这些仍在 0.6.f 的 ijk 播放器中。

### 19.3 代码审查与加固（vc13，2026-12-26）

对 0.6.e / 0.6.f 做静态代码审查后修复并重建；版本名不变，`versionCode` 12 → 13 / 13。`§18` 是「0.6.e 不含内置播放器」的历史记录；`0.6.e` 现已恢复自带轻量播放器与「轻量播放器设置」入口。

**修复内容**

- **`PlayerApi` 取流元数据**：新增 `resolveLiteUrl(PlayerData)`，简单版 `fetchAndLaunchLite` 改走它——UGC 优先 `getVideo(playerData, false)` 取完整 `videoUrl` / `progress` / `danmakuUrl`，失败才回落 `BiliAppApi.getMp4Url` 并补 `danmakuUrl=https://comment.bilibili.com/<cid>.xml`；本地 / 直播已有直链直接返回；番剧仍走 `getBangumi`。`resolveExternalUrl()` 保持 app 优先、失败回落 web，增加 local/live 直链保护，app 成功后也补 `danmakuUrl`。新增 `refreshLiteUrl(PlayerData, UrlCallback)`（后台取流、主线程回调）供错误重试刷新过期直链。
- **空指针**：`VideoInfoFragment.playClick()` 开头判断 `playerData == null`，提示「视频信息仍在加载，请稍候」并返回。
- **`LitePlayerActivity` 生命周期与重试**：15 秒准备超时（`prepareTimeoutRunnable`，在 onPrepared / onError / showError / releasePlayer / onDestroy 清理），文案「加载超时，请检查网络后重试」；`retryPlayback()` 对本地 / 已有 URL 直播直接 `startPrepare()`，在线视频调 `PlayerApi.refreshLiteUrl()` 重新取流（loading + 超时保护，`finishRequested` / `destroyed` / 状态三重防过期回调）；`onBackPressed()` 遵守 `back_disable` 并显式 `finish()`（屏幕返回键仍直接退出）；移除 `onCreate` 无条件 `FLAG_KEEP_SCREEN_ON`，新增 `updateKeepScreenOn()` 仅在 `PREPARING / PREPARED / PLAYING` 保持常亮；`startPrepare()` 重置 `lastKnownPositionMs`，`onPrepared()` 先 `seekTo(startPos)` 再 `start()`；音频状态文案按状态显示「音频播放中 / 已暂停 / 加载中… / 音频播放」；`finish()` 加幂等标记，进度只上报一次。
- **简单版设置入口**：`SettingTerminalPlayerActivity.onCreate()` 按 `!BuildConfig.BUILTIN_PLAYER` 分支——简单版标题「轻量播放器设置」，只列 `player_loop`、`player_background`（注明「仅音频模式下有效」）、`player_autolandscape`、`player_from_last`、`player_audio_only` 5 项；复杂版保持完整列表。`SettingMainActivity` 不再隐藏卡片（简单版改标题「轻量播放器设置」、说明「循环 / 续播 / 横屏 / 听视频」）；`app/src/simple/AndroidManifest.xml` 删除对 `SettingTerminalPlayerActivity` 的 `tools:node="remove"`，保留移除 `PlayerActivity` / `JumpToPlayerActivity` 与新增 `LitePlayerActivity`。`SettingPlayerChooseActivity` 不变。
- **布局小方屏适配**：`activity_lite_player.xml` 根节点移除 `android:keepScreenOn`；音频状态 TextView 加 `@+id/lite_audio_status`；`SeekBar` 高度 40 → 44dp（底栏合计约 98dp，仍低于 240dp）；错误面板 margin/padding 16 → 12dp、错误文字 12sp + `maxLines=6` + 省略、按钮组上边距 8dp，`showError()` 将异常文案截断到 44 字并追加短提示「可点“重试”，或到 设置→播放器选择 换外置播放器」，避免 240×240 下裁掉「重试 / 退出」。

**构建与产物**

- 构建：`gradlew.bat clean assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 15m 52s**（日志 `_check/build_0.6ef_fix.log`；clean 阶段较慢，无编译错误）。
- `dist/wjbili-0.6.e-simple-release.apk`：**2,864,487 B（2.86 MB）**，vc 13，`0.6.e`，`com.RobinNotBad.BiliClient`，label 哔哩终端，md5 `3d04304902f320ed290978da8532d769`；无任何 `.so`；较 vc12 仅 +1,340 B。
- `dist/wjbili-0.6.f-complex-release.apk`：**5,976,501 B（5.98 MB）**，vc 13，`0.6.f`，`com.RobinNotBad.BiliClient.complex`，label 哔哩终端·全功能，md5 `cf83ad6c32519e0859f6a173aca69e66`；保留 5 个 `.so`（`libbrotli` / `libijkffmpeg` / `libijkplayer` / `libijksdl` / `libndkbitmap`）；较 vc12 +203 B。

**校验（日志 `_check/verify_0.6ef_fix.txt`）**

- aapt2 badging：两版均 `minSdk 21 / targetSdk 26`、versionCode 13、versionName `0.6.e / 0.6.f`；包名与 label 如上述。
- apksigner：两版 `Verifies`，v1 true、v2 true、v3 false；debug 证书 DN `C=US, O=Android, CN=Android Debug`，SHA-256 `8d8168ad…cf7d`。
- 清单（xmltree 全限定类名）：simple 65 个 activity，含 `LitePlayerActivity` 与 `SettingTerminalPlayerActivity`，无 `PlayerActivity` / `JumpToPlayerActivity`；complex 79 个 activity，含 `PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity`，无 `LitePlayerActivity`。
- dex/资源：simple dex 含 `LitePlayerActivity`、`SettingTerminalPlayerActivity`，`Ltv/danmaku/ijk/` 与 `tv/danmaku` 均 0 次；complex dex 含 ijk 相关类、无 `LitePlayerActivity`；simple `resources` 中 `activity_lite_player`、`lite_root`、`lite_audio_status`、`lite_seek`、`lite_error_panel`、`lite_btn_retry`、`lite_btn_exit`、`lite_btn_rotate`、`btn_player_play`、`btn_player_pause`、`icon_audio_only_on`、`rotate`、`arrow_back` 均存在；simple 字符串确认「轻量播放器设置 / 仅音频模式下有效 / 循环 / 续播 / 横屏 / 听视频 / 加载超时，请检查网络后重试」已被打包，complex 仅打包「内置播放器设置」、无轻量设置文案（R8 常量折叠生效）。
- R8 mapping / dexdump：simple `LitePlayerActivity` 字段 `tvAudioStatus`、`prepareTimeoutRunnable`、`finishRequested` 保留；`PlayerApi.refreshLiteUrl` 被内联进 `LitePlayerActivity.retryPlayback`，`ensureUgcMeta` 保留；`onBackPressed`、`finish`、`onDestroy`、`onPause` 等回调保留；simple 无 ijk 类引用、无 `.so`；complex 保留 5 个 `.so`。
- 未做项：开发机无 adb 设备，未做真机安装与运行回归。重点手测项：在线单 P / 多 P 续播、本地 MP4 / M4A、循环播放、横屏与旋转、暂停/返回后熄屏与进度只上报一次、断网/直链过期时错误面板重试、在 240×240 小屏确认错误面板「重试 / 退出」按钮可点、简单版「设置 → 轻量播放器设置」5 项可保存并生效。

## 20. 界面按屏幕大小自动适配（vc14，已由 §21 回退）

> 说明：本节方案（短边统一 240dp 强制缩放）不是用户本意，非方屏设备比例会被强行改写；vc15 已恢复原屏幕设置行为并增强轻量播放器，见 §21。以下仅作历史留档。

目标：界面不再假设固定 240×240 px 或依赖用户手动调 DPI，在任意屏幕像素/密度下按屏幕短边自动等比缩放，并让轻量播放器控制栏与错误面板在任意逻辑宽度下都能完整显示。版本名保持 `0.6.e` / `0.6.f`，`versionCode` 13 → 14。

### 20.1 实现

- **全局自动适配**（`BiliTerminal.java`）：
  - 新增常量 `FIT_SCREEN_WIDTH_DP = 240f`，安全范围 72–640dpi；
  - `getAutoFitDensityDpi(Context)`：取 `DisplayMetrics` 短边像素 `min(widthPixels, heightPixels)`，`targetDpi = round(smallestPx * 160 / 240)`，结果夹到 72–640；
  - `getFitDisplayContext(Context)` 重写为：手动 `density ≥ 72` 时以手动值为准；否则用自动计算结果乘以 `dpi` 倍率（默认 1.0，非法值回落 1.0）。克隆 `Configuration` 后更新 `densityDpi`、`fontScale = 1f`、`screenWidthDp / screenHeightDp / smallestScreenWidthDp`；若结果与当前配置一致直接返回原 Context，否则 `createConfigurationContext(configuration)`。按短边（而非当前 orientation 宽度）计算，横竖屏保持同一基准；目标由绝对像素计算，重复 `attachBaseContext` 不会叠加缩放。
  - 覆盖范围：`BaseActivity` 及其全部子类、`LitePlayerActivity`、`SplashActivity`、`PlayerActivity`、`BiliTerminal.context`（Application 上下文）。`GeetestActivity` 继承 `AppCompatActivity` 且仅承载 WebView 极验页，不在自动适配范围。
- **手动设置页**（`SettingUIActivity.java` + `strings.xml`）：Density 输入框在未手动覆盖时显示 `<autoDpi>(自动)`；「恢复默认」重置为自动值并清除手动 `density`；`desc_setting_ui` / `desc_setting_ui_density` 说明默认按屏幕自动适配（240dp 基准）、`dpi` 倍率是自动适配之上的额外缩放、手动填写 ≥72 的 density 会覆盖自动适配。
- **轻量播放器布局**（`activity_lite_player.xml`）：
  - 底栏 4 个控制按钮（`-10s`、播放/暂停、`+10s`、旋转）由固定 `48dp` 宽改为 `layout_width=0dp` + `layout_weight=1`，等分底栏宽度（240dp 逻辑宽度下约 56dp/个，仍 ≥44dp 触控区）；
  - 错误面板按钮组由 `wrap_content` 改为 `match_parent`，`重试` / `退出` 各 `0dp + weight=1`，去掉 `minWidth=72dp`，窄屏下也不会挤出面板；高度保持 48dp。

### 20.2 构建、产物与校验

- 增量构建：`gradlew.bat assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 5m 7s**（日志 `_check/build_0.6ef_autofit.log`；首次增量因残留 `merged-not-compiled-resources` 缓存失败，清理该中间目录后重跑成功，未改代码逻辑）。
- 产物（`dist/`）：
  - `wjbili-0.6.e-simple-release.apk`：**2,865,044 B（2.86 MB）**，vc 14，`0.6.e`，`com.RobinNotBad.BiliClient`，label 哔哩终端，md5 `ac407e53c908bf7c2652b4a7f2c76073`；无 `.so`；较 vc13 +557 B。
  - `wjbili-0.6.f-complex-release.apk`：**5,976,925 B（5.98 MB）**，vc 14，`0.6.f`，`com.RobinNotBad.BiliClient.complex`，label 哔哩终端·全功能，md5 `037e2f5d932451155f1d80862d94e911`；保留 5 个 `.so`；较 vc13 +424 B。
- 校验（`_check/verify_0.6ef_autofit.txt` 及 aapt2 xmltree/resources）：
  - aapt2 badging：两版 `minSdk 21 / targetSdk 26`、versionCode 14、versionName `0.6.e` / `0.6.f`；
  - apksigner：两版 v1+v2 通过，debug 证书 SHA-256 `8d8168ad…cf7d`；
  - 清单：simple 65 个 activity（含 `LitePlayerActivity`、`SettingTerminalPlayerActivity`，无 `PlayerActivity` / `JumpToPlayerActivity`）；complex 79 个 activity（含 `PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity`，无 `LitePlayerActivity`）；
  - dex/资源：simple 无 `.so`、`Ltv/danmaku/ijk/` 0 次，complex 保留 5 个 `.so` 与 ijk 类；`BiliTerminal.getAutoFitDensityDpi` / `getFitDisplayContext` 在 mapping 中保留（R8 重命名/内联后仍存在）；`activity_lite_player` 的二进制 XML 中 `layout_weight` 共 8 处（底栏 4 按钮 + 错误面板 2 按钮 + 其他权重布局）；`desc_setting_ui` / `desc_setting_ui_density` 已包含 240dp 自动适配说明。
- 未做项：开发机无 adb 设备，未做真机/多分辨率模拟器实测；重点手测 240×240、320×320、480×480 及横屏下的整体比例、轻量播放器底栏/错误面板、设置页 `(自动)` 显示与恢复默认。

### 20.3 已知边界

- 自动适配以短边 240dp 为基准，若设备有系统栏/挖孔占用内容区，实际可用像素小于 `DisplayMetrics` 时仍以系统上报像素计算；极端分辨率受 72–640dpi 安全钳制，不会无限缩放。
- 用户手动 `density` ≥72 时仍按手动值覆盖（原样保留高级设置能力）；调得过大/过小时可能超出布局，属预期的手动覆盖行为，可点「恢复默认」回到自动适配。
- `fontScale` 固定 1.0 以保证小屏布局稳定，不跟随系统字体大小设置。

## 21. 恢复原屏幕设置 + 轻量播放器增强（vc15，2026-12-27）

用户澄清：vc14 的「短边统一 240dp 全局强缩放」不符合本意（非方屏设备会被强制改比例）；本意是沿用软件「设置 → 界面设置」里原有的屏幕分辨率/密度/缩放/边距那套设置，**默认跟随设备自身屏幕分辨率适配**，并保留这些设置项。同时要求把 0.6.e 轻量播放器改好：支持旋转、进度条调小、增加倍速；弹幕非必须。`versionCode` 14 → 15，`versionName` 保持 `0.6.e` / `0.6.f`。

### 21.1 恢复原屏幕设置

- `BiliTerminal.java`：移除 `FIT_SCREEN_WIDTH_DP` / `FIT_MIN_DENSITY_DPI` / `FIT_MAX_DENSITY_DPI` 与 `getAutoFitDensityDpi(Context)`；`getFitDisplayContext(Context)` 还原为原始实现——读取 `dpi`（默认 1.0），当 `!DPI_FORCE_CHANGE && dpiTimes == 1.0F` 时直接返回原 Context（按系统默认屏幕分辨率/dp 显示），只有用户手动设置倍率或强制变更时才 `createConfigurationContext` 调整 `densityDpi`。
- `SettingUIActivity.java`：`density_input` 默认值改回 `<系统DisplayMetrics.densityDpi>(默认)`（原 `(自动)` 移除）；「恢复默认」同样恢复系统默认值；原有 `ui_scale_input`（`dpi`，0.25–5.0，默认 1.0）、`ui_padding_horizontal`（`paddingH_percent`，默认 0）、`ui_padding_vertical`（`paddingV_percent`，默认 0）、`density_input`（`density`，默认 -1，≥72 才保存）、`switch_round`（`player_ui_round`）全部保留，未删除。
- `strings.xml`：`desc_setting_ui`、`desc_setting_ui_density` 恢复原说明文字（去掉 240dp 自动适配描述）。
- 局部自适应保留：`activity_lite_player.xml` 底栏 4 按钮与错误面板 2 按钮的 `layout_weight=1` 均分布局保留，随页面实际宽度自适应，不依赖全局缩放。

### 21.2 轻量播放器增强（0.6.e）

- **旋转三态**：`orientationMode` 由布尔 `landscape` 改为 `ORIENT_PORTRAIT / ORIENT_LANDSCAPE / ORIENT_SENSOR`；点击旋转按钮按「竖屏 → 横屏 → 自动旋转 → 竖屏」循环，`applyOrientationMode()` 分别请求 `SCREEN_ORIENTATION_PORTRAIT` / `SCREEN_ORIENTATION_SENSOR_LANDSCAPE` / `SCREEN_ORIENTATION_SENSOR`；Toast 提示当前方向；`updatePlayButtons()` 同步更新旋转按钮 `contentDescription`；`onConfigurationChanged` 保持播放并重新计算画面尺寸。初始方向仍按 `player_autolandscape` / `ui_landscape`（以及 `dev_player_rotate_software` 跳过横屏）读取。
- **倍速**：顶栏新增 `lite_btn_speed`（48dp 触控，显示 `1.0x`，非 1.0x 文字变粉色）；`SPEED_OPTIONS = {0.5, 0.75, 1.0, 1.25, 1.5, 2.0}`，单击循环切换、长按恢复 `1.0x`；使用 `MediaPlayer.getPlaybackParams()` / `setPlaybackParams()`（`android.media.PlaybackParams`，API 23+）；Android 5.x 给出 Toast「当前系统不支持倍速（需 Android 6.0 及以上）」并维持 1.0x；倍速存入 `SharedPreferences` 的 `lite_playback_speed`，`onPrepared` 自动播放与恢复播放后经 `applyPlaybackSpeedAfterStart()` 重新应用，暂停时仅记录目标倍速、恢复时应用，避免 `setPlaybackParams` 在暂停态误启动播放；设置失败自动回退 `1.0x` 并提示。
- **细进度条**：新增 `drawable/lite_seek_track.xml`（layer-list，2dp 轨道：背景 `stroke`、缓冲 `pink_soft`、进度 `pink`）与 `drawable/lite_seek_thumb.xml`（10dp 粉色圆点 + 1dp 浅色描边）；`lite_seek` 设置 `maxHeight/minHeight=2dp`、`paddingTop/Bottom=14dp`、`paddingStart/End=6dp`，保持 `layout_height=44dp` 触控区不变，视觉明显变细。
- **弹幕**：不加入（用户确认非必须）；0.6.f 仍保留完整 ijk + 弹幕。

### 21.3 构建、产物与校验

- 增量构建：`gradlew.bat assembleSimpleRelease assembleComplexRelease --console=plain` → **BUILD SUCCESSFUL in 5m 49s**（日志 `_check/build_0.6ef_vc15.log`；构建前删除 `app/build/intermediates/merged-not-compiled-resources/{simple,complex}/release` 避免缓存报错）。
- 产物（`dist/`）：
  - `wjbili-0.6.e-simple-release.apk`：**2,867,181 B（2.87 MB）**，vc 15，`0.6.e`，`com.RobinNotBad.BiliClient`，label 哔哩终端，md5 `1ca7eef6fe3291b2511ff7916b8f6ef1`；无 `.so`；较 vc14 +2,137 B。
  - `wjbili-0.6.f-complex-release.apk`：**5,977,947 B（5.98 MB）**，vc 15，`0.6.f`，`com.RobinNotBad.BiliClient.complex`，label 哔哩终端·全功能，md5 `ec6abe5e5d5bae60e1633333d1b19406`；保留 5 个 `.so`；较 vc14 +1,022 B。
- 校验（`_check/verify_0.6ef_vc15.txt` + manifest 全限定类名复核）：
  - aapt2 badging：两版均 `minSdk 21 / targetSdk 26`、versionCode 15、versionName `0.6.e` / `0.6.f`；
  - apksigner：两版 v1+v2 通过，debug 证书 SHA-256 `8d8168ad…cf7d`；
  - 清单：simple 65 个 activity，含 `LitePlayerActivity` / `SettingTerminalPlayerActivity`，无 `PlayerActivity` / `JumpToPlayerActivity`；complex 79 个 activity，含 `PlayerActivity` / `JumpToPlayerActivity` / `SettingTerminalPlayerActivity`，无 `LitePlayerActivity`；
  - dex/资源：simple 无 `.so`、`Ltv/danmaku/ijk/` 0 次，complex 保留 5 个 `.so` 与 ijk 类；`getAutoFitDensityDpi` 在两版 mapping 中均已不存在、`getFitDisplayContext` 保留；原设置项 `ui_scale_input` / `ui_padding_horizontal` / `ui_padding_vertical` / `density_input` / `switch_round` 资源均在；自动适配说明文案已清除、原说明「有效范围为0.25~5.00」在资源中；simple dex 含 `setPlaybackParams` / `Landroid/media/PlaybackParams;`、屏幕方向与倍速提示文案、`lite_playback_speed`；APK 布局（`res/Ss1.xml`）确认顶栏 `1.0x` 倍速按钮、SeekBar `maxHeight/minHeight=2dp`、`paddingTop/Bottom=14dp`、自定义 track/thumb 引用，底栏 4 按钮仍为 weight 均分。
- 未做项：开发机无 adb 设备，未做真机安装与运行回归；重点手测：非方屏设备默认比例、界面设置缩放/边距/Density/圆屏适配、轻量播放器三态旋转、Android 6.0+ 倍速切换与暂停/续播保持、细进度条拖动、错误面板按钮显示。
