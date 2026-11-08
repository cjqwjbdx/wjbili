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

## 数据层：双通道 + 自动回落（重要）

登录与取流已经是完整的手机客户端身份（appkey + `access_key`）。其余 21 处请求通过
`BiliAppFallback` **优先以手机端身份发起**（原接口路径与返回结构不变，额外带 appkey 签名），
`code != 0` 或异常时自动回落 web WBI 链路。这样既把 bilimiao 的身份体系接进来，又不会因为
`x/v2/*` 的 JSON 字段差异导致列表空白——彻底删除 WBI/Cookie 类需要先抓包核对 12 个接口，
详见 `docs/DESIGN.md` §10.3。

实验室设置里有「手机端 API 通道」开关（`wjbili_app_api`），真机若被风控可一键关闭。

登录与后续请求**必须使用同一套 appkey**（HD：`dfca71928277209b`）；
APP 版 appkey `1d8b6e7d45233436` 无法走 TV 扫码，全工程不得混用。

## 上游与许可证

- 底座：`https://gitee.com/RobinNotBad/BiliClient` / `https://github.com/huanli233/BiliClient`（`develop`），GPL-3.0
- API 参考：`https://github.com/10miaomiao/bilimiao2`（`network/ApiHelper.kt`、`MiaoHttp.kt`、`apis/AuthApi.kt`、`PlayerAPI.kt`），GPL-3.0
- 接口补丁参考：`https://github.com/jiabenguiyin/BiliTerminal-Revival`
- 抽奖接口依据：`bilibili-API-collect`「获取动态详情 / 抽奖信息」

两侧均 GPL-3.0。本工程复制了常量、签名逻辑与接口定义，保留上游版权声明；
分发衍生 APK 时须同样以 GPL-3.0 提供源码。根目录 `LICENSE` 为上游原文件。

## 注意

第三方客户端存在账号风控，请用小号测试。硬编码 appkey 与 build 号 `1450000` 随时可能失效。
