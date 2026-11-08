# -*- coding: utf-8 -*-
import sys

ROOT = './'

# ---------------------------------------------------------------- readme
p = ROOT + 'readme.md'
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
old = """## 数据层：双通道 + 自动回落（重要）

登录与取流已经是完整的手机客户端身份（appkey + `access_key`）。其余 21 处请求通过
`BiliAppFallback` **优先以手机端身份发起**（原接口路径与返回结构不变，额外带 appkey 签名），
`code != 0` 或异常时自动回落 web WBI 链路。这样既把 bilimiao 的身份体系接进来，又不会因为
`x/v2/*` 的 JSON 字段差异导致列表空白——彻底删除 WBI/Cookie 类需要先抓包核对 12 个接口，
详见 `docs/DESIGN.md` §10.3。

实验室设置里有「手机端 API 通道」开关（`wjbili_app_api`），真机若被风控可一键关闭。

登录与后续请求**必须使用同一套 appkey**（HD：`dfca71928277209b`）；
APP 版 appkey `1d8b6e7d45233436` 无法走 TV 扫码，全工程不得混用。
"""
new = """## 数据层：严格 android_hd 单一身份（0.3.0）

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
"""
n = s.count(old)
print('readme section hits =', n)
if n != 1:
    sys.exit(2)
s = s.replace(old, new)
s += """
## 0.3.0 改动（严格对齐 bilimiao 登录体系）

- 新增 `BiliAuth.java`（bilimiao `BilimiaoCommCore` 登录态）与 `BiliRsa.java`（`RSAUtil`）。
- 重写 `BiliAppApi` 登录段：二维码 local_id 改为稳定 buvid、login_session_id 用无横线 UUID，
  补齐 `web/key`、`oauth2/login`、`sms/send`、`login/sms`。
- `LoginApi` 统一三种登录方式的结果；`QRLoginFragment` 不再手写 SharedPreferences 保存。
- `SpecialLoginActivity` 改为账号密码 / 短信登录页，删除 `activity_login_special.xml`。
- `NetWorkUtil.appHeaders()` 补齐 bilimiao 的全部请求头；`ConfInfoApi.signWBI` 在
  bilimiao 模式下短路；`BiliAppFallback` 去 WBI 路径与参数、默认不再回落 web。
- `SplashActivity` 在 bilimiao 模式下跳过匿名 Cookie 检查与旧版 Cookie 刷新链。
"""
open(p, 'w', encoding='utf-8', newline='\n').write(s)

# ---------------------------------------------------------------- DESIGN.md
p = ROOT + 'docs/DESIGN.md'
s = open(p, encoding='utf-8').read().replace('\r\n', '\n')
a = '> 路径：`$PROJECT_DIR`'
n = s.count(a)
print('design anchor hits =', n)
if n != 1:
    sys.exit(2)
s = s.replace(a, a + """
>
> **0.3.0 修订（2026-11-08）**：本文 §3 / §6 / §10 中「两套身份并存、web 自动回落、TV 登录」为第一/二轮历史状态，已被 0.3.0 的「单一 android_hd 身份」取代。当前实现以文末 **§12** 为准。""")
s += """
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
"""
open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('DOCS OK')
