# AsterPets

简约风格的 Android 桌面宠物。支持**明日方舟 Spine 模型**与 **Live2D 模型**，可实时调节大小、透明度、触摸区域，并支持摄像头人脸追踪驱动 Live2D。

<p align="center">
  <img src="docs/screenshot-main.png" width="30%" alt="主界面与模型列表" />
  <img src="docs/screenshot-models.png" width="30%" alt="已导入模型" />
  <img src="docs/screenshot-drawer.png" width="30%" alt="设置抽屉" />
</p>

<p align="center">
  <sub>内置模型 · 已导入分组 · 显示与触摸设置（v1.1.0 实机截图）</sub>
</p>

<p align="center">
  <sub>⚠️ <code>docs/</code> 内的截图经过量化压缩以减小仓库体积，色彩与细节有损失，<br/>
  实际效果请自行下载体验。</sub>
</p>

<p align="center">
  <a href="https://github.com/Leiwanting/AsterPets/releases/latest"><img alt="版本" src="https://img.shields.io/github/v/release/Leiwanting/AsterPets?include_prereleases&label=VERSION"></a>
  <a href="LICENSE"><img alt="许可证" src="https://img.shields.io/github/license/Leiwanting/AsterPets?label=LICENSE"></a>
  <img alt="最低系统版本" src="https://img.shields.io/badge/ANDROID-8.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="主要语言" src="https://img.shields.io/badge/JAVA-007396?logo=openjdk&logoColor=white">
  <img alt="构建所需 JDK" src="https://img.shields.io/badge/OPENJDK-17%2B-007396?logo=openjdk&logoColor=white">
</p>

<p align="center">
  <a href="https://github.com/Leiwanting/AsterPets/releases/latest"><b>⬇ 下载 APK</b></a>
  ·
  <a href="https://gitee.com/laevataina/AsterPets">Gitee 镜像</a>
</p>

---

## 特性

### 多语言
简体中文 / 繁體中文 / English / 日本語，四种语言各 280 条文案完全对齐。

- 默认跟随系统，也可在侧边栏「语言」里单独指定，切换即时生效（`recreate()` 重新走 `attachBaseContext`）
- API 33+ 额外注册了 `localeConfig`，系统设置里能直接看到「应用语言」入口
- 角色名与皮肤名也走资源，切语言后列表跟着变

### 深色模式
跟随系统深浅色自动切换，`values-night/` 提供一整套配色。

- 背景用偏蓝深灰（`#0F1116`）而非纯黑，长时间看不刺眼
- 主色提亮到 `#5B85FF`，避免深底上蓝色发闷
- 状态栏 / 导航栏图标颜色随深浅色反转（`windowLightStatusBar`）

### 崩溃捕获
没有电脑、装不了 adb 的场景下最实用的功能。

- 全局 `UncaughtExceptionHandler` 把堆栈写进 `files/last_crash.txt`
- 下次启动自动弹窗，可一键复制或跳转日志页
- 不吞异常，该闪退还是闪退 —— 只是留下证据

### 双渲染引擎
- **Spine**：`spine-webgl.js` 3.8 运行时，支持明日方舟全部 Spine 骨骼动画
- **Live2D**：`pixi.js` 6.5 + Cubism Core 5.1 + `pixi-live2d-display`（Cubism 4）

### 内置模型

共 **12 个明日方舟 Spine 模型**，开箱即用；也可以随时「下载模型」自行导入更多。

| 模型 | 类型 | 说明 |
|---|---|---|
| 维什戴尔 | Spine | 默认服装 |
| 维什戴尔 | Spine | 忒斯特收藏/XV |
| 维什戴尔 | Spine | 成就之星/IX |
| 维什戴尔 | Spine | 动态立绘 |
| 维什戴尔 | Spine | 动态立绘 · 忒斯特收藏/XV |
| 阿米娅 | Spine | 默认服装 |
| 阿米娅 | Spine | 见习联结者 |
| 陈 | Spine | 默认服装 |
| 凯尔希 | Spine | 默认服装 |
| 白面鸮 | Spine | 默认服装 |
| 白面鸮 | Spine | 见习联结者 |
| 白面鸮 | Spine | 幽静 |

> **版权说明：为什么只内置明日方舟模型**
>
> - **明日方舟模型**：素材版权归 **鹰角网络（Hypergryph）** 所有。上游
>   [Ark-Models](https://github.com/isHarryh/Ark-Models) 的版权声明原文是
>   「本仓库中所有素材其版权归属上海鹰角网络有限公司所有。不得用于商业用途，不得损害版权方的利益。」
>   —— **只禁商用，没有禁止再分发**。它本身就是全量模型公开仓库（约 1.1 GB），
>   [arkpets-lite](https://github.com/DYXDQ/arkpets-lite) 也内置了白面鸮。
>   本项目按「**非商业 + 标注版权归属**」使用，请勿商用。
> - **Live2D 官方示例模型**（Hiyori / Mao / 初音未来）：**不内置**。
>   Live2D Free Material License 4.1.1 条是 **No Redistribution**，1.10 条把
>   「上传到服务器供第三方访问」也算再分发，且 with or without consideration（免费开源也不例外）。
>   这是明文禁止，和明日方舟的「仅禁商用」不是一回事。想用就去 Live2D 官网下载后自行导入。
> - **Spine Runtimes**：官方 FAQ 明确「不能以 GPL/LGPL/BSD/MIT 等任何协议发布」，
>   再分发必须附带许可证与版权声明，所以 `licenses/` 里有原文、APK 里也打了副本。
>
> 历史：v1.0.1 曾把 15 个内置模型全部移除（当时误读了上游条款）；
> v1.1.0 按上面的真实条款把 12 个明日方舟模型加回，Live2D 三个不加。

### 桌宠行为
- 随机状态机：待机 / 走动 / 坐下 / 睡觉 / 特殊动作
- 走动时窗口真实位移，撞到屏幕边缘自动掉头
- 轻点互动、拖动移动并记忆位置
- **宽幅动作自适应**：Special 这类超宽演出（可达待机宽度的 4 倍）会自动缩放，完整显示
- **底部留白可调**：避开不同 ROM 的手势导航条

### 模型管理
- **搜索**：按角色名 / 皮肤名实时筛选（模型数 > 8 时才显示搜索框）
- **最近优先**：记录最近用过的 8 个模型，可切换排序
- **批量管理**：多选删除已导入模型
- **缩略图缓存**：LRU + 按显示尺寸采样解码，滚动列表不再反复解大图

### 省电
- **定时自动隐藏**：设定时间段内隐藏桌宠（支持跨零点，如 23:00 → 07:00）
- **息屏暂停渲染**：监听 `ACTION_SCREEN_OFF`，把 WebView 从窗口移除，彻底停掉 rAF
- **行走节拍器按需启动**：只在真正走动时以 16ms 间隔跑，停下立刻 `removeCallbacks`

### 摄像头人脸追踪
基于 MediaPipe FaceLandmarker，实时驱动 Live2D 参数：
- 头部转动（X/Y/Z）
- 眨眼（眼睑开合）
- 张嘴（口型）
- 眼球视线
- 眉毛动作

采用**驱动式更新**：接管模型的 `update()` 循环，在 `coreModel.update()` 前写入参数，避免被动作/物理系统覆盖。

### 下载导入
- 粘贴模型直链（Spine 三件套 / Live2D json+png）
- **粘贴仓库目录地址**：自动调 GitHub / Gitee 的 contents API 递归展开成文件列表
  - 支持 `https://github.com/o/r/tree/ref/path`、`https://gitee.com/o/r/tree/ref/path`
  - 也支持 `blob` / `raw` 形式与 `raw.githubusercontent.com`
  - 递归深度上限 4 层、最多 120 个文件，避免误点仓库根目录
  - 只挑模型相关后缀（`.skel` / `.atlas` / `.png` / `.json` / `.moc3`），不拉 README
- 粘贴压缩包链接，自动下载 → 解压 → 识别 → 安装
- 支持格式：`zip` / `7z` / `rar`（含 RAR5）/ `tar` / `tar.gz` / `tar.bz2` / `tar.xz` / `gz` / `bz2` / `xz`
- 自动在压缩包内递归查找模型，同一目录多套模型会全部识别
- 导入后用设备端真实渲染生成缩略图

> **⚠️ 文件名必须保持原样**
>
> 明日方舟的资源名里有 `#`（如 `build_char_128_plosis_epoque#3.png`），
> 而 atlas 文件内部引用的贴图名就是这个原文。
> 下载时如果把它 sanitize 成 `_`，落盘文件名与 atlas 引用对不上，纹理必然 404。
> 所以 `Downloader.guessName()` 只做「防路径穿越」的最小替换，其余字符一律保留。
>
> 另外 Gitee contents API 返回的 `download_url` 里 `#` 是**未编码**的，
> 直接请求会被当成 URL fragment 截断。App 不用这个字段，统一自己拼 raw 直链并编码。

### 实时日志
内置日志面板，支持：
- 新日志实时追加（无需关闭重开）
- 按标签过滤（PET / JS / FACE / SIZE / HTTP / ERR / CRASH）
- 暂停与智能跟随滚动
- 方便无电脑环境下排查问题

### 重置
- **重置位置**：把桌宠放回屏幕中央
- **重置所有设置**：显示 / 触摸 / 动作全部恢复默认，但**不动**已选模型、桌宠位置和语言

---

## 系统要求

| 项 | 值 |
|---|---|
| 最低版本 | Android 8.0 (API 26) |
| 目标版本 | Android 11 (API 30) |
| 测试环境 | HarmonyOS 4.2 / HUAWEI P40 |
| 架构 | 全平台（无 native 代码） |

> **关于 targetSdk**：停在 30 是有意为之。API 31+ 对悬浮窗和前台服务有更严格的限制，而本应用不依赖新 API。侧载场景不受 Google Play 的 targetSdk 要求约束。

---

## 调试版（debug）

每个 Release 除了正式版，还附一个 `-debug` 包。它和正式版**可以同时安装**，互不影响。

| | 正式版 | debug 版 |
|---|---|---|
| 包名 | `com.laevatain.aster` | `com.laevatain.aster.debug` |
| 应用名 | Aster桌宠 | Aster桌宠 Debug |
| 版本名 | `1.1.0` | `1.1.0-debug` |
| `android:debuggable` | false | **true** |
| 签名 | 同一个密钥 | 同一个密钥 |
| WebView 远程调试 | 关 | **开**（`chrome://inspect`） |

### 它多了什么

- **`adb logcat`** —— 看系统级日志，包括崩溃堆栈、WebView 报错
- **`chrome://inspect`** —— 连上电脑的 Chrome，直接 inspect 桌宠的 WebView：
  看 JS 报错、Canvas 状态、网络请求、改 CSS 实时试效果
- **`run-as`** —— `adb shell run-as com.laevatain.aster.debug` 可以把
  `files/aster.log`、`files/last_crash.txt` 拉出来

### 怎么用

```bash
# 1. 手机开 USB 调试，连电脑
adb devices

# 2. 看日志（可以过滤）
adb logcat -s AsterPet AsterPreviewSvc AsterLog

# 3. 拉 App 内日志
adb shell run-as com.laevatain.aster.debug cat files/aster.log > aster.log

# 4. WebView 调试：电脑 Chrome 打开
chrome://inspect
# 找到 Aster桌宠 Debug → 点 inspect
```

> WebView 的 DevTools 连接**默认是关的**，而且不受 `android:debuggable` 影响 ——
> 必须在代码里显式调 `WebView.setWebContentsDebuggingEnabled(true)`。
> 本应用只在检测到 `FLAG_DEBUGGABLE` 时才开，所以正式版里这个入口始终关闭。

### 本地构建 debug 版

```bash
ASTER_DEBUG=1 bash build.sh
# 产物：build/Aster-v1.1.0-debug.apk
```

---

## 构建

### 1. 准备依赖

```bash
bash tools/fetch-deps.sh
```

会下载：
- `libs/commons-compress-1.12.jar` — 解压 zip/7z/tar/gz/bz2/xz
- `libs/xz-1.9.jar` — xz 支持
- `libs/slf4j-api-1.7.36.jar` — commons-compress 的日志接口
- `libs/junrar-android.jar` — RAR / RAR5
- `tools/r8.jar` — R8 编译器

### 2. 准备 Android SDK

需要 `android.jar`（API 33）和 `build-tools`（含 aapt2 / zipalign / apksigner）。

```bash
# 方式 A：用环境变量指定
export ANDROID_HOME=/path/to/android-sdk
export BUILD_TOOLS=$ANDROID_HOME/build-tools/34.0.0

# 方式 B：直接放文件
cp $ANDROID_HOME/platforms/android-33/android.jar sdk/android-33.jar
```

### 3. 签名密钥

首次构建会自动生成 `tools/aster_keystore.jks`。

**这个文件必须妥善保存** —— 丢失后无法覆盖安装，用户必须先卸载（会丢失所有设置和导入的模型）。

也可以用环境变量指定自己的密钥：

```bash
export ASTER_KS=/path/to/my.jks
export ASTER_KS_PASS=yourpassword
export ASTER_KS_ALIAS=youralias
```

### 4. 构建

```bash
echo "1.1.0" > VERSION
bash build.sh
```

产物：`build/Aster-v1.1.0.apk`（v1 + v2 + v3 签名）

### 版本号规则

`VERSION` 文件是唯一来源，遵循 SemVer 2.0.0：

```
MAJOR.MINOR.PATCH            # 正式版，如 1.0.0
MAJOR.MINOR.PATCH-alpha.N    # 预发布，如 1.1.0-alpha.1
  1     0     0
```

`versionCode` 自动计算为 `MAJOR*10000 + MINOR*100 + PATCH`，并有单调递增保护
（`.version_code` 记录历史最大值，低于它时自动 +1）。

---

## 项目结构

```
AndroidManifest.xml
build.sh                    # 构建脚本（aapt2 → javac → R8 → 打包 → 签名）
proguard-rules.pro          # R8 规则（不混淆，仅压缩）
VERSION                     # 版本号单一来源

assets/
  pet.html                  # 渲染页模板
  spine-webgl.js            # Spine 3.8 WebGL 运行时
  face-map.js               # MediaPipe blendshape → Live2D 参数映射
  l2d/                      # pixi.js + Cubism Core + pixi-live2d-display
  face/                     # MediaPipe 模型（wasm + task）
  models/                   # 内置模型（12 个明日方舟 Spine）

src/com/laevatain/aster/
  MainActivity.java         # 主界面：模型列表 + 抽屉 + 导入面板
  PetService.java           # 悬浮窗服务（透明 WebView）
  PreviewService.java       # 离屏渲染生成缩略图
  PetHtml.java              # 生成渲染页（资源内嵌策略）
  PetWebClient.java         # 拦截请求，从文件系统提供资源
  Model.java / ModelStore.java      # 模型元数据与存储
  Downloader.java / ArchiveExtractor.java
  ModelDetector.java / ModelImporter.java
  AssetIndex.java           # 资源索引（AssetManager.list 不可靠的兜底）
  Prefs.java / LogCat.java / ToastUtil.java

libs/                       # 第三方 jar（fetch-deps.sh 下载）
res/                        # 布局、主题、图标
tools/                      # R8、签名密钥、依赖脚本
test/                       # 开发期验证脚本（非正式测试）
```

---

## 技术说明

### 资源加载策略

页面通过 `https://aster.local/` 加载，由 `PetWebClient.shouldInterceptRequest` 从文件系统提供资源。

- 小文件（skel / atlas / moc3 / json）内嵌为 base64 data URL
- 大纹理走 `res/` 相对路径
- 页面体积从 8MB 降到 ~2MB

### 自适应缩放

不同模型的骨架单位差别很大（基建小人约 400 单位，动态立绘约 1800 单位）。`computeFit()` 遍历所有 slot 顶点求真实包围盒，据此计算缩放。

> **踩坑记录**：Spine 3.8 没有 `Skeleton.getBounds()`，只有 `SkeletonBounds`，且它只统计「包围盒附件」，多数角色模型没有，会得到全 0。必须遍历顶点。

`computeWorldVertices` 有两套签名：
```js
// RegionAttachment
att.computeWorldVertices(slot.bone, out, 0, 2);
// MeshAttachment
att.computeWorldVertices(slot, 0, n, out, 0, 2);
```

传错参数会写不进数据，读出来全是 `undefined`。

### 每个动作单独适配

同一个模型的不同动作包围盒可能差好几倍。例如维什戴尔「成就之星/IX」：

| 动作 | 宽度 |
|---|---|
| Idle | 245 |
| **Special** | **1020**（4.17 倍） |

只按 Idle 算缩放，Special 播放时会横向溢出窗口 3 倍。所以每个动作单独计算并缓存，播放时平滑过渡。

### 人脸追踪的驱动方式

`Cubism4InternalModel.update()` 内部最后会调用 `coreModel.loadParameters()`，把参数恢复成动作开始时的快照。所以：

- ❌ 在 `beforeModelUpdate` / `afterMotionUpdate` 里写参数 → 会被冲掉
- ✅ 关掉 `autoUpdate`，自己用 rAF 驱动：`im.update()` → 写参数 → `cm.update()`

同时需要处理 `eyeBlink`：模型自带 `EyeBlink` 分组时保留内建眨眼，否则才由人脸数据接管。

### 窗口尺寸与导航栏

`getMetrics()` 在部分 ROM（含 HarmonyOS 手势导航）上仍返回全屏高度，导致悬浮窗底部被导航栏盖住。所以必须主动查询导航栏高度：

```java
WindowInsets.Type.navigationBars()  // API 30+
// 退回读系统资源
getIdentifier("navigation_bar_height", "dimen", "android")
```

再加一层用户可调的「底部留白」兜底。

### 前台服务的坑

`Context.startForegroundService()` 启动的 Service **必须在 5 秒内调用 `startForeground()`**，否则系统抛 `ForegroundServiceDidNotStartInTimeException` 直接杀掉整个进程。

本项目踩过这个坑：`PreviewService`（生成缩略图）原本用 `startForegroundService()` 启动，但它只是个几百毫秒的短任务，压根没实现前台通知。结果是「导入模型完成后几秒钟突然闪退」，堆栈还指向 `ActivityThread`，很难联想到 Service。

修复思路：

- 短任务一律用 `startService()`，不要为了「保活」滥用前台服务
- 真需要前台时，在 `onStartCommand()` **第一行**就 `startForeground()`，不要等异步回调
- 加一层兜底：即使被 `startForegroundService()` 拉起，也在 `onStartCommand()` 立刻补一个低优先级通知

```java
// PreviewService 现在的做法
public static void requestAll(Context c, List<String> ids) {
    c.startService(intent);          // 不是 startForegroundService
}

@Override public int onStartCommand(Intent it, int flags, int startId) {
    ensureForeground(startId);       // 兜底，正常流程不触发
    ...
}
```

另外缩略图依赖「1x1 透明悬浮窗 + 离屏 WebView」，**没有悬浮窗权限时每次都会失败**。现在会先检查 `Settings.canDrawOverlays()`，没权限直接清空队列退出，不做无谓尝试。

---

## 已知问题

- 部分 Live2D 模型（如 Mao）没有 `ParamMouthOpenY`，口型参数是 `ParamA`（已在代码中兼容）
- 部分 Live2D 模型的 `LipSync` / `EyeBlink` 分组为空，只能依赖人脸追踪驱动
- 躺/坐姿势时窗口不跟随，模型可能有偏移
- 摄像头人脸追踪在快速切换模型时偶发 `Failed to fetch`（已加重试，未根治）

---

## 模型源与加速

国内访问 `raw.githubusercontent.com` 经常被连接重置。App 内置了**自动镜像回退**：

| 顺序 | 源 | 说明 |
|---|---|---|
| 1 | Gitee 镜像 | 国内直连，最快 |
| 2 | cdn.jsdelivr.net | jsDelivr 官方 CDN |
| 3 | fastly / gcore | jsDelivr 备节点 |
| 4 | gh-proxy.com | 社区反代 |

原地址失败时自动换下一个，无需手动处理。

> **关于 Gitee 镜像仓库 `AsterPets-Models`**
>
> 该仓库之前镜像了 `DYXDQ/arkpets-lite` 的白面鸮 3 套皮肤（`res/Ptilopsis/{1,2,3}`），
> 现已清空，仅保留作自有素材仓库。需要导入模型时，直接粘贴原始仓库地址即可，
> App 会自动走上面的镜像回退链（Gitee 回退只针对公开镜像，不再依赖该仓库）。

## 交流

| 平台 | 地址 |
|---|---|
| QQ 群 | **858520095** |
| Telegram | https://t.me/AsterPets |
| 问题反馈 | [GitHub Issues](https://github.com/Leiwanting/AsterPets/issues) |

提问题前建议先看 App 内的「查看日志」，把日志一起发出来，定位会快很多。

## 免责声明

- 本项目的**代码**以 AGPL-3.0-only 授权
- **内置模型素材**来自《明日方舟》，版权归 **鹰角网络（Hypergryph）** 所有。
  上游 Ark-Models 仅要求**非商业使用**、不损害版权方利益，**请勿商用**
- **不内置任何 Live2D 示例模型**（Hiyori / Mao / 初音未来）：Live2D Free Material License
  明文禁止再分发。用户自行导入的模型版权归其原权利人所有，请自行确认授权
- **Spine Runtimes**（`assets/spine-webgl.js`）**不属于 AGPL 范围**，单独按
  [Spine Runtimes License](licenses/Spine-Runtimes-License-Agreement.txt) 授权。
  该协议与 AGPL-3.0 不兼容，且要求再分发时附带许可证与版权声明（原文在 `licenses/`）
- **Live2D Cubism Core** 按 Live2D Proprietary Software License Agreement 授权（Redistributable Code）；
  商业发布前请自行确认 Live2D 的发布许可要求
- **junrar** 遵循 UnRAR License：只用于解压，不得用于重新实现 RAR 压缩算法
  （原文见 [`licenses/UnRAR-License.txt`](licenses/UnRAR-License.txt)）
- 完整的第三方组件与许可证清单见 [`THIRD-PARTY.md`](THIRD-PARTY.md)，
  许可证原文在 [`licenses/`](licenses/)
- 本项目与鹰角网络、Live2D Inc.、Esoteric Software 无任何关联

---

## 许可证

[GNU Affero General Public License v3.0 only](LICENSE)

```
Copyright (C) 2025 Laevatain

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as published
by the Free Software Foundation, version 3 of the License only.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.
```

---

## 相关文档

| 文档 | 内容 |
|---|---|
| [FAQ.md](FAQ.md) | 常见问题：安装、模型导入、耗电、后台被杀… |
| [CHANGELOG.md](CHANGELOG.md) | 版本更新日志 |
| [CONTRIBUTING.md](CONTRIBUTING.md) | 如何提 issue、参与开发、构建与提 PR |
| [THIRD-PARTY.md](THIRD-PARTY.md) | 第三方开源项目与模型资源的许可证 |
| [SECURITY.md](SECURITY.md) | 漏洞报告方式、安全模型、已知设计取舍 |
| [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) | 贡献者行为准则 |
| [AUTHORS](AUTHORS) | 作者与贡献者 |
| [LICENSE](LICENSE) | AGPL-3.0-only 许可证全文 |
