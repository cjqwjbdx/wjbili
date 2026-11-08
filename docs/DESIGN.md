# wjbili 设计基线（Spec）

> 状态：**已批准**。上游方案 `哔哩终端魔改方案_512MB_Android5.md v2` 已由用户审阅，本文件按 2026-11-08 确认的新范围修订，作为本工程内的设计基线。
> 路径：`$PROJECT_DIR`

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

> 本轮只落地了第 2 项（Glide 全局配置）与二维码尺寸；其余为**验收项**，在下一轮布局改造时逐条核对。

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
- **两套身份并存期间**，未登录的 web 接口仍可能拉 Cookie 刷新链；第二轮全量切完后才能真正删掉 `ConfInfoApi / CookieRefreshApi / CookiesApi`。
- 上游 2.9.8-fix 只有 APK、公开仓库未同步源码，源码基线就是 `develop` / `v2.9.5-fix` 这一带。

## 10. 第二轮清单（本轮刻意未做，避免编译错误成片）

1. **物理删直播**：`activity/live/*`、`activity/search/SearchLiveFragment.java`、`adapter/LiveCardAdapter.java`、`api/LiveApi.java`、`model/Live*.java`、对应 layout 与 Manifest 条目 + 菜单入口。
2. **物理删弹幕渲染**：`DanmakuFlameMaster` 模块、`PlayerDanmuClientListener`、`DanmakuApi` 的 WBI/seg.so 分支、`PlayerActivity` 弹幕开关；从 `settings.gradle` 移除该模块。可同时移除 `:brotlij`（只服务直播弹幕压缩）。
3. 把 `VideoInfoApi / SearchApi / RecommendApi` 迁到 `app.bilibili.com/x/v2/*`，重写 Model。
4. 删 WBI/Cookie 类（`ConfInfoApi / CookieRefreshApi / CookiesApi / DmImgParamUtil`），`NetWorkUtil` 只留 `appHeaders()`。
5. 小屏布局改造：单列、44 dp 触控、`contentDescription`、列表 `override(240,135)`、加载骨架。
6. 评估 R8 后方法数：若 < 65K，把 `multiDexEnabled` 设为 `false` 再省一个 dex 的常驻开销。
7. （可选）B 档 gRPC `PlayView` 兜底：`playurl.proto` 16 KB、零 import，`protoc --java_out=lite` 生成 Java 类复用现有 `protobuf-javalite`；注意修上游两个 bug（帧头长度应为 4 字节大端、`OkHttpClient` 必须单例）。
8. 抽奖 UI 入口：挂在动态详情页，展示 `LotteryApi.LotteryInfo`。

## 11. 许可证

上游 BiliClient 与 bilimiao2 均为 **GPL-3.0**，协议兼容。本工程实际复制了常量、签名逻辑与接口定义，须保留上游版权声明并注明来源；分发衍生 APK 时需以 GPL-3.0 提供对应源码。工程根目录 `LICENSE` 为上游原文件。
