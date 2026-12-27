<div align="center">

# wjbili

面向 **Android 5.x / 512 MB 内存 / 手表小方屏** 的哔哩终端魔改版

基于 [哔哩终端 BiliClient](https://gitee.com/RobinNotBad/BiliClient) `2.9.5-fix` / `develop`，
接入 [bilimiao2](https://github.com/10miaomiao/bilimiao2) 的**手机 B 站 API（appkey 身份体系）**

[下载最新版](https://github.com/cjqwjbdx/wjbili/releases/latest) · [全部版本](https://github.com/cjqwjbdx/wjbili/releases) · [设计文档](docs/DESIGN.md) · [构建说明](docs/BUILD.md)

</div>

---

## 项目介绍

wjbili 是一个以「小屏、老设备也能流畅刷 B 站」为目标的第三方哔哩终端客户端，基于 BiliClient 裁剪和重写：

- **数据层**：对齐 bilimiao2 的 `android_hd` 手机端身份体系，统一使用 `BiliAppSign` 签名与 `access_key` 登录态，不再混用 Web Cookie / WBI。
- **登录**：支持扫码、账号密码、短信验证码三种方式，补齐极验验证链路，密码仅用于本次登录、不保存到本机。
- **播放**：0.6.e 使用纯 Java 轻量播放器（系统 `MediaPlayer`，不携带 `.so`）；0.6.f 保留内置 ijk 播放器与弹幕能力，也可切换凉腕 / 小电视等外置播放器。
- **性能**：`minSdk 21 / targetSdk 26`，只打 `armeabi-v7a`；关闭大内存堆、收紧 Glide 内存缓存与 Bitmap 配置；R8 全包裁剪 + 资源压缩。
- **适配**：默认跟随系统屏幕分辨率与密度，不强制改变画面比例；保留界面大小、横纵向边距、Density、圆屏适配等手动设置。

## 最新版本：0.6.e / 0.6.f（versionCode 15）

> APK 统一通过 [GitHub Releases](https://github.com/cjqwjbdx/wjbili/releases) 发布，不提交到源码仓库；历史版本与完整更新说明也在 Releases 中归档。

| | 0.6.e 最轻量版 | 0.6.f 全功能版 |
|---|---|---|
| 安装包 | `wjbili-0.6.e-simple-release.apk` | `wjbili-0.6.f-complex-release.apk` |
| 体积 | **2.87 MB**（无任何 `.so`） | **5.98 MB**（5 个 `.so`） |
| 包名 | `com.RobinNotBad.BiliClient` | `com.RobinNotBad.BiliClient.complex` |
| 桌面名称 | 哔哩终端 | 哔哩终端·全功能 |
| 定位 | 老设备、小屏优先；系统 MediaPlayer 轻量播放器 | 功能完整；内置 ijk 播放器、弹幕与全部扩展模块 |

两版可同时安装。0.6.e 与 0.5.0 同包名，可直接覆盖升级；0.6.f 为独立包名，可与 0.6.e 共存。

### 本版更新

- **轻量播放器（0.6.e）**：纯 Java `MediaPlayer + SurfaceView`，只增加约 10 KB；支持竖屏 / 横屏 / 自动旋转三态切换、0.5x–2.0x 六档倍速（长按恢复 1.0x，Android 6.0+ 生效，倍速会记忆）、2dp 细轨道 + 小滑块进度条；支持历史续播、洗脑循环、默认横屏、熄屏继续播放（音频模式）和听视频模式。暂停、续播或切换循环后倍速保持。轻量播放器不含弹幕、字幕、清晰度切换和分 P 切换。
- **界面换新**：卡片式菜单、粉色高亮、统一图标与 48dp 最小触控区域；覆盖推荐、视频详情、搜索、设置、登录、消息与播放器。状态与列表空态、加载态、错误态统一重做。
- **屏幕与界面设置**：撤销 vc14 的全局强制缩放，默认跟随设备自身分辨率 / 密度；原「界面设置」全部保留（界面大小 0.25–5.0x、横向 / 纵向边距、Density、圆屏适配）。轻量播放器底栏与错误面板按钮改为等分自适应。
- **登录补齐**：扫码、账号密码、短信验证码；内置离线极验页处理 `-105` 验证，常见错误码中文化，短信验证码 60 秒倒计时，密码不落盘。
- **自动抽奖后台化**：移除界面端的抽奖入口、列表与详情页；启动后在后台扫描关注流最多 3 页（2 小时节流），按正文要求自动完成关注、点赞、转发、评论。动作间隔 1.2 秒，每日最多参与 20 条，本地去重 300 条；仅登录后生效，可在「设置 → 实验室」查看「自动抽奖（无界面）」与自动评论内容。
- **极致瘦身**：0.6.e 相比旧版 vc9（5.66 MB）降至 2.87 MB（−49.3%）；0.6.e 移除 ijkplayer 与全部原生库，R8 全包混淆裁剪 + `shrinkResources`，极验页去掉 jQuery，应用图标等 5 张 PNG 转 WebP。
- **0.6.f 完整模块**：保留直播、弹幕、动态、追番、创作中心、大会员、入站必刷、更新检查等全部功能，设置页为「内置播放器设置」。

### 安装

从 [Releases](https://github.com/cjqwjbdx/wjbili/releases/latest) 下载对应 APK 后执行：

```bash
adb install -r wjbili-0.6.e-simple-release.apk
adb install -r wjbili-0.6.f-complex-release.apk
```

APK 使用自签名证书（v1 + v2 验签通过），仅供自用；如需对外分发请使用自己的签名密钥。

## 注意

- 第三方客户端存在账号风控风险，请优先使用小号测试；硬编码 appkey 与 build 号 `1450000` 可能随时失效。
- 自动抽奖会修改关注、点赞、转发、评论数据，首次使用前请在「设置 → 实验室」确认开关状态并自行评估风险。

## 上游与许可证

- 底座：[BiliClient](https://gitee.com/RobinNotBad/BiliClient)（[GitHub 镜像](https://github.com/huanli233/BiliClient)），GPL-3.0
- API 参考：[bilimiao2](https://github.com/10miaomiao/bilimiao2)，GPL-3.0
- 接口补丁参考：[BiliTerminal-Revival](https://github.com/jiabenguiyin/BiliTerminal-Revival)
- 抽奖接口依据：`bilibili-API-collect`「获取动态详情 / 抽奖信息」

本工程复制了上游的常量、签名逻辑与接口定义并保留版权声明；根目录 `LICENSE` 为上游原文件。分发衍生 APK 时须同样以 GPL-3.0 提供源码。