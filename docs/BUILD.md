# 构建说明

## 1. 本机环境实测（2026-11-08）

| 项 | 实测值 |
|---|---|
| JDK | Microsoft OpenJDK **21.0.8**、另有 JDK 25；**没有 JDK 11/17** |
| Gradle wrapper | 上游 `gradle-7.4-bin`；本机 `~/.gradle/wrapper/dists` 另有 **8.9 / 8.13** 缓存 |
| Android SDK | `%LOCALAPPDATA%/Android/Sdk`；原本只有 `platforms/android-36`、`build-tools 35.0.0 / 36.1.0`，**无 cmdline-tools** |
| 上游构建配置 | AGP **7.3.1** / Gradle **7.4** / `compileSdk 33` / `targetSdk 26` |

## 2. 已为本机补齐的东西

1. **Android 33 平台**：SDK 原本缺 `platforms/android-33`，已从 Google 官方 `platform-33_r02.zip` 安装到
   `%LOCALAPPDATA%/Android/Sdk/platforms/android-33`（`android.jar` 26 MB，`AndroidVersion.ApiLevel=33`）。
2. **build-tools 30.0.3**：AGP 7.3.1 自动下载安装（构建日志可见 license accepted → installed）。
3. **清掉 42 个损坏的 POM 缓存**：`~/.gradle/caches/modules-2/files-2.1` 下有 42 个 `.pom` 文件**整份都是 NUL 字节**
   （历史遗留，不是本工程造成），导致报 `[Fatal Error] xxx.pom:2:1: 前言中不允许有内容` 与
   `Could not resolve androidx.emoji2:emoji2:1.2.0`。已按「首字节不是 `<`」精确识别并删除，让 Gradle 重新拉取。
4. **`local.properties`** 已生成为 `sdk.dir=%LOCALAPPDATA%/Android/Sdk`（已加入 `.gitignore`）。
5. **便携 JDK 17**：从清华 Adoptium 镜像下载 `OpenJDK17U-jdk_x64_windows_hotspot_17.0.20.1_1.zip`（182 MB），
   解压到工程内 `.tools/jdk-17.0.20.1+1/`（已加入 `.gitignore`，可随时删除，不污染系统 PATH）。
6. **本机 Gradle 依赖缓存修复**：除 42 个损坏 `.pom`，还有 36 个 `.module` 全是 NUL 字节；
   已按首字节特征（`<` / `{` / `PK`）精确识别并删除。`.jar` / `.aar` 全部正常，未动。

## 3. 关键坑：不要用 `./gradlew` 直接构建

上游 wrapper 是 Gradle 7.4，其 Groovy 3.0.9 无法解析 JDK 21 的 class 文件（major 65）：

```
Could not compile settings file ... Unsupported class file major version 65
```

> **最终结论：用路线 B（JDK 17 + 上游 wrapper）构建成功。** 路线 A 能跑到 Java 编译，
> 但 AGP 7.3.1 与 Gradle 8.13 在 D8 / JdkImageTransform 阶段不兼容，无法产出 APK。

**两条可选路：**

### 路线 A（实测不可行，仅作记录）——沿用本机 Gradle 8.13 + JDK 21

Gradle 8.13 缓存已在本机，AGP 7.3.1 实测能与之协同工作到编译阶段，不需要下载 JDK：

```bash
cd "$PROJECT_DIR"
"$HOME/.gradle/wrapper/dists/gradle-8.13-bin/ap7pdhvhnjtc6mxtzz89gkh0c/gradle-8.13/bin/gradle" \
  :app:assembleDebug --no-daemon
```

> 缓存 hash 目录名可能因机器而异，用 `ls ~/.gradle/wrapper/dists/gradle-8.13-bin/` 查一下即可。
>
> **实测失败点**：依赖解析通过后，`:app:compileDebugJavaWithJavac` 报
> `JdkImageTransform` 调用 JDK 21 的 `jlink.exe` 失败；换 `:app:assembleDebug` 则
> `DexingWithClasspathTransform: D8 java.lang.NullPointerException`。属 AGP 7.3.1 与 Gradle 8.13 的组合问题，
> 与业务代码无关。不要在这条路上继续浪费时间。

### 路线 B（最终采用，已 BUILD SUCCESSFUL）——JDK 17 + 上游 wrapper

JDK 17 与 `platforms/android-33` 均已就位，直接：

```bash
cd "$PROJECT_DIR"
export JAVA_HOME="$PROJECT_DIR/.tools/jdk-17.0.20.1+1"
bash gradlew :app:assembleDebug --no-daemon
```

> GitHub/Adoptium 官方源在本机代理下下载 190 MB zip 被中断（`schannel: server closed abruptly`）；
> 换清华镜像 `https://mirrors.tuna.tsinghua.edu.cn/Adoptium/17/jdk/x64/windows/` 后 23 秒完成。

## 4. 常用命令

**每次构建前都要先设 `JAVA_HOME`**（否则会落到 JDK 21 报 `major version 65`）：

```bash
cd "$PROJECT_DIR"
export JAVA_HOME="$PROJECT_DIR/.tools/jdk-17.0.20.1+1"

# 只编译 Java，快速定位源码错误（不打包，最快）
bash gradlew :app:compileDebugJavaWithJavac --no-daemon --offline

# 打 debug APK
bash gradlew :app:assembleDebug --no-daemon --offline

# 打 release APK（R8 + shrinkResources，已签名，可直接安装）
bash gradlew :app:assembleRelease --no-daemon --offline

# 依赖损坏 / 缺依赖时强制刷新（去掉 --offline）
bash gradlew :app:assembleRelease --no-daemon --refresh-dependencies
```

> `--offline` 只在依赖已缓存后可用。首次跑 `assembleRelease` 会去拉
> `com.android.tools.lint:lint-gradle:30.3.1`（`extractReleaseAnnotations`），
> 必须联网；之后就可以一直 `--offline`。

产物：
- debug：`app/build/outputs/apk/debug/app-debug.apk`
- release：`app/build/outputs/apk/release/app-release.apk`
- 交付副本：`dist/wjbili-0.1.0-release.apk`（`dist/*.apk` 不入库）

## 5. 签名层独立验证（不依赖 Android SDK）

`BiliAppSign.java` 是纯 Java，可单独编译，用于确认签名算法与 bilimiao2 的 Kotlin 实现一致：

```bash
javac -encoding UTF-8 -d /tmp/wjbuild \
  app/src/main/java/com/RobinNotBad/BiliClient/api/BiliAppSign.java
```

固定参数（`ts=1730000000, avid=170001, cid=280001, fnval=1`）下：

| 实现 | sign |
|---|---|
| bilimiao2 `ApiHelper.getSing(Map, secret)`（Python 复现） | `b11b01d098fff1aac8c2e579cc97b7f9` |
| wjbili `BiliAppSign.sign()`（javac 编译后运行） | `b11b01d098fff1aac8c2e579cc97b7f9` |

**一致**。

## 6. 真机验证清单（编译通过后）

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell dumpsys meminfo com.RobinNotBad.BiliClient     # PSS / Dalvik Heap / Native Heap
```

- 打印 `getMemoryClass()`，确认 48~64 MB；Java heap 稳态目标 ≤ 32 MB。
- 连刷 50 个视频后 heap 是否回落，不 OOM。
- 外置播放器是否读取 `headers` / `referer` / `ua` extra（不读会 403，代码会自动回落内置）。
- `fnval=1` 取不到 durl 时回落是否正常；`-404` 风控表现。
- `access_key` 过期后 `refreshToken` 是否可用。
- `x/v2/view` / `x/v2/search` 的返回字段（迁移 Model 前必须抓包核对）。

---

## 7. 第一轮构建结果（debug，历史记录）

```
BUILD SUCCESSFUL in 5m 6s — 84 actionable tasks: 84 executed
```

产物：`app/build/outputs/apk/debug/app-debug.apk`（**11 MB**，1197 个条目）。

| 验证项 | 结果 |
|---|---|
| 所有 Java 源码（含新增 `BiliAppSign` / `BiliAppApi` / `LotteryApi`）编译 | 通过 |
| 新增类进入 dex | `classes17.dex`（`BiliAppSign` 另见 `classes7.dex`），全部命中 |
| `androidx.multidex` 支持库 | 已彻底移除，dex 中无 `MultiDex` 字符串 |
| 打包 ABI | 仅 `armeabi-v7a`（x86 / mips 已去掉） |
| dex 数量 | **18 个** — 印证「保留除直播/弹幕外全部功能」时 `multiDexEnabled true` 是必需的 |

**注意**：debug 包仍打进 5 个 native 库（`libijkffmpeg.so` 4.4 MB、`libbrotli.so`、`libndkbitmap.so` 等）。
默认外置播放路径不会加载它们，但 APK 体积与安装占用仍在；第二轮物理删除直播/弹幕后
（`DESIGN.md` §10）可把 `ijkplayer-java` / `DanmakuFlameMaster` / `brotlij` 三个模块一起从
`settings.gradle` 移除，届时 dex 数与 native 体积都会有明显下降。release 构建还会经 R8 + `shrinkResources`。
（第二轮已按此完成，结果见 §8。）

---

## 8. 第二轮构建结果（release，最终交付）

```
BUILD SUCCESSFUL in 5m 42s — 72 actionable tasks: 16 executed, 56 up-to-date
```

交付文件：`dist/wjbili-0.1.0-release.apk`，**5.34 MB**（第一轮 debug 包 11 MB）。

| 验证项 | 结果 |
|---|---|
| `apksigner verify` | **Verifies**，v1 (JAR) + v2 均 true，签名者 1 个（Android Debug 证书） |
| 可直接安装 | 是。`signingConfig signingConfigs.debug`，无需额外密钥配置 |
| dex 数量 | **1 个 `classes.dex`**（R8 后方法数已低于 65K，release 实际不需要多 dex） |
| 打包 ABI | 仅 `armeabi-v7a` |
| native 库 | 只剩 3 个 ijkplayer 回落所需：`libijkffmpeg.so` / `libijkplayer.so` / `libijksdl.so` |
| 新增类进入 dex | `BiliAppSign` / `BiliAppApi` / `BiliAppFallback` / `LotteryApi` / `LotteryActivity` 全部命中 |
| 已删内容确认 | dex 中无 `master.flame`、`DanmakuFlameMaster`、`DanmakuApi`、`LiveApi`、`LiveInfoActivity`、`hearttouch`、`MultiDex` |
| APK 条目数 | 1169 |

第一轮 debug 包里的 `libbrotli.so`、`libndkbitmap.so` 与 mips / x86 目录已从 `app/libs` 物理删除。

**`multiDexEnabled` 结论**：release 经 R8 后只有 1 个 dex，该开关对最终包已无实际影响；
但 debug 构建不 minify 时方法数仍超 65K，因此配置里保留 `true`。minSdk 21 下由 ART 原生处理，
没有 `androidx.multidex` 支持库开销（dex 中已验证无 `MultiDex`）。

**签名提醒**：用的是 AGP 自带 debug keystore，只适合自用/测试。若要分发，请换成自己的 jks
并把口令放进不入库的 `keystore.properties`（`.gitignore` 已忽略 `*.jks` / `*.keystore`）。

安装命令：

```bash
adb install -r "./dist/wjbili-0.1.0-release.apk"
```
