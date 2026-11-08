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

## 本轮改动

| 类别 | 内容 |
|---|---|
| 数据层 | 新增 `BiliAppSign`（appkey/appsec MD5 签名，**纯 Java、零 Android 依赖**）与 `BiliAppApi`（TV 扫码、`fnval=1` MP4 直链、`x/v2/view`、`x/v2/search`、`refreshToken`） |
| 登录 | Web 扫码 + Cookie + SSO → **TV 扫码 + access_key**；本地只存 `access_key / refresh_token / mid`，二维码 320→240 px |
| 播放 | 默认走单文件 MP4 + 外置播放器，ijkplayer 的 native 解码内存不进主进程；失败自动回落内置链路 |
| 抽奖 | 新增 `LotteryApi`，**只读**查询动态抽奖信息（开奖时间/状态/参与人数/奖品）；不做自动转发/关注/参与 |
| 内存 | Glide MemoryCache 8 MB + BitmapPool 4 MB + `PREFER_RGB_565`；删 `android:largeHeap`；只打 `armeabi-v7a`；删 4 个零引用依赖（含 2 个带 native `.so` 的 brotli 库） |
| 构建 | `minSdk 21`（ART 原生多 dex，去掉 `androidx.multidex` 与 `MultiDex.install`）；`rootProject.name = wjbili` |

**签名算法已验证**：固定参数下与 bilimiao2 的 Kotlin `ApiHelper.getSing()` 输出逐字节一致
（`b11b01d098fff1aac8c2e579cc97b7f9`）。

## 两套身份并存（重要）

本轮只把「登录 + 取流 + 详情/搜索示例」切到手机端身份，其余 `api/*` 类暂时仍走 web WBI + Cookie。
这样每个中间态都能编译，也方便逐接口抓包比对。`x/v2/view` 的 JSON 结构与 web 端不同，
Model 必须逐个重写，不能只改 URL。全量切换与物理删除直播/弹幕代码见 `docs/DESIGN.md` §10。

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
