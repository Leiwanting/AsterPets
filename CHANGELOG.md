# 更新日志

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)。
版本号来源是仓库根的 [`VERSION`](VERSION) 文件。

> 完整 Release 说明（含下载链接）见
> [GitHub Releases](https://github.com/Leiwanting/AsterPets/releases)。

---

## [1.6.3] - 2026-12-25

### 修复

- **多宠物 / 快速切模型后偶发满屏 `__SPINE_JS__ is not defined`**：
  `PetHtml.cleanupOldRuns` 以前只保护**一个**全局 `activeDir`，而多宠物每只都有自己的
  页面目录。同时有 4 个以上构建（多只宠物 + 预览缩略图）时，某只宠物刚建好、还没
  来得及 `loadUrl` 的目录会被清理掉 → WebView 请求 `pet.html` 落空 →
  回退到了 APK assets 里那份**未替换占位符的模板**，于是满屏
  `__SPINE_JS__ / __FACE_MAP_JS__ / __L2D_JS__ / __CFG__ is not defined`，宠物白屏。

  本次修复：
  - 构建目录改为**引用计数 pin / unpin**，所有正在显示的宠物目录都不会被清理；
  - 目录名加自增序号，同一毫秒内的两个构建不再撞名互相覆盖（会显示成同一只模型）；
  - `PetWebClient` 不再把 `assets/pet.html` 当页面回退（assets 只放行 `face/` 人脸资源），
    页面丢失时先返回一张空白页，并回调服务自动重建页面；
  - `loadPage` 加载前若发现页面文件已被清掉，立即重建重试；
  - 预览服务用完目录也会 unpin，不再占着旧目录。

### 版本号

`versionCode` 10602 → 10603。

---

## [1.6.2] - 2026-12-25

### 修复

- **「本地文件」导入压缩包必失败**（ENOENT）：
  `ModelImporter.importArchive()` 是异步的（自己开线程），
  但 `importFromUri()` 的 finally 立刻把 cache 里的临时副本删了 → 那边读的时候 404。
  现在交出去后由 `importArchive` 的 finally 负责删。

### 版本号

`versionCode` 10601 → 10602。

---

## [1.6.1] - 2026-12-25

### 调整

- 底部留白默认值 4% → **0%**（还是显得大）

### 版本号

`versionCode` 10600 → 10601。

---

## [1.6.0] - 2026-12-25

### 变更

- **多宠物改成不限只数**：主宠物 + 任意多只额外宠物
  - 设置页「多宠物」→「管理宠物」：列表里每一点都可以 换模型 / 改大小 / 重置位置 / 删除
  - 「+ 新增宠物」→ 选模型即可添加（默认 100% 大小，落在左下角）
  - 额外宠物用 JSON 存在 Prefs（`extra_pets`），位置独立保存
- **物理开关**（设置 → 动作区）：
  - 「物理引擎（甩出）」：关掉后松手不会飞出去
  - 「物理碰撞」：开时撞屏幕边缘 / 其它宠物反弹；关掉后直接停下
  - 每只宠物都有自己的碰撞箱（= 窗口矩形），甩出时会互相碰撞反弹
- **底部留白默认值 16% → 4%**：之前的默认值太高，宠物看着悬在半空

### 版本号

`versionCode` 10500 → 10600。

---

## [1.5.0] - 2026-12-25

### 新增

- **多宠物**：可以同时养 **2 只**（各自模型 / 位置 / 大小 / 独立行为）
  - 设置页新增「多宠物」区：开「第二只宠物」→ 选模型 → 可调第二只大小（40%~250%）
  - 第二只默认落在左下角；拖动后的位置单独记（`pos2_x/pos2_y`），重开还在原地
  - 两只各跑各的：各自的行走节拍器、甩出物理、摸头/摸脚动作
  - AI 碎念随机挑一只说；定时隐藏 / 息屏暂停 对两只同时生效
  - 切「独立触控窗口」/ 改数量 → 立即重建窗口（位置保留）
- `PetService` 内部重构：每只桌宠封装成 `Unit`（窗口 + WebView + 状态机），
  外层只管全局调度（sleep / 场景模式 / 碎念 / 通知）

### 版本号

`versionCode` 10400 → 10500。

---

## [1.4.0] - 2026-12-23

### 新增 / 修复

- **独立触控窗口修复变淡（Android 12+ 80% 透明度限制）**
  - 原因：独立触控窗口开启后渲染窗口必须 `FLAG_NOT_TOUCHABLE`，而 Android 12+ 会把
    不可触摸的悬浮窗限制在 0.8 不透明度（ArkPets-Lite 也是这个坑）
  - 新增 `AsterAccessibilityService`（不读屏幕内容），开启后在系统无障碍里看到
    「AsterPets 覆盖层」；启用后窗口改用 `TYPE_ACCESSIBILITY_OVERLAY`，系统豁免限制，恢复满不透明
  - 设置页 / 抽屉「触摸」区新增「无障碍覆盖层（修复变淡）」入口，点了跳到系统无障碍设置
- **触摸框更大**：默认 120%，范围 25%～150%（原来最多 100%）
- **修**：切换「独立触控窗口」开关后窗口类型/标志不会立刻重建立（要重开桌宠才生效），
  现在会立刻重建窗口

### 版本号

`versionCode` 10300 → 10400。

---

## [1.3.0] - 2026-12-23

### 新增

- **启动动画**：图标弹性放大（Overshoot）+ 光晕扩散淡出 + 名称 / 副标题依次渐显，
  整页淡出后进入主界面（约 1.4 秒，每次进程只播一次，语言切换 recreate 不会重播）
  - 纯代码构建的 overlay，播完即 `removeView`，不占额外布局/资源

### 版本号

`versionCode` 10203 → 10300。

---

## [1.2.3] - 2026-12-23

### 变更

- **Ark-Models 模型库改走 Gitee 镜像**（`gitee.com/fuyufjh/Ark-Models`）：
  GitHub 未登录 contents API 只有 60 次/小时，展开一个模型目录就耗 1 次，很容易撞限流
- 粘贴 `github.com/isHarryh/Ark-Models/...` 地址时也会**自动优先用 Gitee 镜像展开**，
  镜像缺的模型（718/977）自动回落 GitHub
- 修：`#` 编码 —— `113_cqbw_epoque#7` 这类目录名以前拼进 URL 会被当成 fragment 截断，
  现在 `#` → `%23` 正常解析

### 版本号

`versionCode` 10202 → 10203。

---

## [1.2.2] - 2026-12-23

### 修复

- **戳一戳时模型悄悄缩小 / 左右位移**（宽幅动作自适应误判）
  - 原因：`computeFit` 对每个动作单独算包围盒并按它重算缩放与居中，
    Interact 的包围盒和待机（Relax）只差几个百分点（白面鸮/1 高 +8%），
    凯尔希 Interact 的包围盒中心右移 24 单位 → 每戳一下缩放变小、往左偏
  - 修复：只有「明显更大 / 更宽」的动作才换自己的 fit ——
    宽高比 > 1.3（Sleep 躺平）、或比待机宽 45% / 高 25% 以上（Special / 动态立绘）；
    其余动作用待机 fit，缩放与位置不再抖

### 版本号

`versionCode` 10201 → 10202。

---

## [1.2.1] - 2026-12-23

### 变更

- **齿轮 ⚙ 按钮**：主界面顶栏新增齿轮按钮，打开独立设置页 `SettingsActivity`
- **☰ 侧边栏恢复原样**：☰ 仍然打开抽屉（内容不变），侧边栏与设置页并存

### 版本号

`versionCode` 10200 → 10201。

---

## [1.2.0] - 2026-12-23

### 新增

- **独立设置页 `SettingsActivity`**：原来侧边栏（抽屉）的所有设置项全部搬到设置页
  - 顶栏返回 + 可滚动内容，控件样式沿用抽屉那套（分段、开关、滑条、时间选择）
  - 顶栏 ☰ 按钮现在打开设置页；侧边栏代码保留在 `MainActivity` 未删（以后还可能用）
  - 设置页里改了语言会重建主界面；点「下载模型」会返回主界面并打开导入面板

### 变更

- **摸头/戳一戳重新设计**：
  - 轻点 → 戳一戳（Interact；Live2D 按头/身分 TapHead|FlickHead 与 TapBody|Tap 分组）
  - **长按（≥600ms 不拖动）→ 特殊动作（Special）**，带一次震动反馈
  - 原来「点身体就播 Special」的映射已去掉（之前只有带 Special 的模型会这样）

### 版本号

`versionCode` 10101 → 10200。

---

## [1.1.1] - 2026-12-23

### 新增

- **透明背景截图**（抽屉 → 保存截图）：从渲染 canvas 直接导出 PNG（Live2D 用 PIXI extract，
  Spine 直接 canvas.toDataURL），背景透明；保存到相册 `Pictures/AsterPets/`（API 29+），
  旧系统存到应用图片目录；需要桌宠正在运行

### 版本号

`versionCode` 10100 → 10101。

---

## [1.1.0] - 2026-12-23

新功能：TTS 朗读、时间段场景模式、摸头互动 + 甩出物理、Ark-Models 模型库浏览器、Android 13/14 适配。

### 新增

- **AI 碎念 TTS 朗读**（AI 碎念设置页）：勾选后气泡里的话会用系统 TTS 念出来，
  可按文本内容自动选语言（假名→日语 / 汉字→中文 / 其它跟系统），语速可调 50~200%；
  引擎懒加载、全程吞异常，不影响没有 TTS 的设备
- **时间段场景模式**（抽屉 → 省电）：白天 / 夜间各绑定一个模型，到点自动切换；
  夜间区间支持跨零点，时间与模型在抽屉里直接选
- **摸头互动**：轻点头部 / 身体触发不同反应（Live2D 走 TapHead|FlickHead / TapBody|Tap 分组，
  Spine 摸身体有 Special 时播 Special）；点击位置按窗口高度 42% 分界
- **拖拽甩出物理**：拖住桌宠甩出去会带初速飞出去，受重力下落、撞墙/落地反弹、摩擦停稳，
  最后保存位置；飞行中再点住会立刻停住
- **Ark-Models 模型库浏览器**（下载模型面板 →「浏览 Ark-Models 模型库」）：
  读 isHarryh/Ark-Models 的 `models_data.json` 索引（约 2 MB，缓存 24 小时），
  搜索干员 / 皮肤名点一下就填好目录地址并开始导入（走现有的 RepoDir + 镜像回退）
- **Android 13/14 适配**：targetSdk 30 → 33；Android 13+ 启动桌宠时请求
  `POST_NOTIFICATIONS`；`registerReceiver` 在 Android 13+ 传 `RECEIVER_NOT_EXPORTED`

### 版本号

`versionCode` 10002 → 10100。

---

## [1.0.2] - 2026-12-22

**订正版权判断**：加回 12 个明日方舟 Spine 模型，Live2D 示例模型继续不内置。

### 变更

- 加回 **12 个内置明日方舟 Spine 模型**（维什戴尔 5 + 阿米娅 2 + 陈 1 + 凯尔希 1 + 白面鸮 3）
  及其预览图，开箱即用；`DEFAULT_ID` 恢复为 `Wisadel/1`
- **Live2D 官方示例模型（Hiyori / Mao / 初音未来）继续不内置** ——
  Live2D Free Material License 4.1.1 条明文 **No Redistribution**，与方舟素材条款不同
- 订正 v1.0.1 里对上游条款的误述：Ark-Models 版权声明原文仅为
  「版权归属上海鹰角网络有限公司所有。不得用于商业用途，不得损害版权方的利益。」，
  **并未禁止再分发**；Ark-Models 自身全量公开、arkpets-lite 也内置白面鸮
- README / THIRD-PARTY.md / licenses/README.md / 四语言应用文案同步更新
- 补回 `docs/` 三张 v1.0.2 实机截图（均为内置 Spine 模型，不含 Live2D 示例）

### 保留（v1.0.1 已做）

- `licenses/` 许可证原文目录 + APK 内 `assets/licenses/` + 关于页应用内阅读
- Spine / pixi-live2d-display 版权头；Spine 不属于 AGPL 范围的说明
- `ModelStore.find()`、`PetService.loadPage()` 的 null 兜底，无模型引导卡片

### 版本号

`versionCode` 10001 → 10002，可直接覆盖安装。

---

## [1.0.1] - 2026-12-22

合规整改：补齐第三方许可证，**暂时移除全部内置模型**（次日 1.0.2 订正后加回方舟模型）。

### 破坏性变更（重要）

- **移除全部 15 个内置模型**（12 个明日方舟 Spine + 3 个 Live2D）。APK 从 ~31 MB 降到 ~7 MB。
  导入功能完全保留，模型改为由用户自行导入。原因见 README「模型需自行导入」与 `THIRD-PARTY.md`：
  - ~~明日方舟素材版权归鹰角网络所有，上游 Ark-Models / Ark-Pets / arkpets-lite 均声明不授予再分发权~~
  （**此句为误述，已在 1.0.2 订正**：Ark-Models 仅声明版权归属鹰角网络、禁止商用，未禁止再分发）
  - Live2D 示例模型受 Free Material License 约束，4.1.1 条是 **No Redistribution**
- **删除 `docs/` 下三张截图**（内容是已移除的内置模型素材），新版截图待补
- README 删除 Gitee `AsterPets-Models` 模型镜像仓库的说明

### 新增

- `licenses/` 目录：Spine Runtimes License、UnRAR License、PixiJS MIT、
  pixi-live2d-display MIT、Live2D Cubism Core 声明 + 索引 `licenses/README.md`
- `build.sh` 构建时把 `licenses/*.txt` 打进 APK 的 `assets/licenses/`
- 关于页「第三方许可证 → 查看详情」可在应用内直接阅读许可证原文（等宽、可滚动、可选中）
- `assets/spine-webgl.js` 补 Spine 版权头；`assets/l2d/cubism4.min.js` 补 MIT 版权头
- 删除当前模型后自动回退到剩余模型里的第一个；一个都不剩才清空选择

### 修复

- `ModelStore.find()` 在空内置列表上 `get(0)` 会越界崩溃；现在返回 `null`
- `PetService.loadPage()` 收到 `null` 模型会 NPE；现在提示「没有可用模型」并停止服务
- 没有模型时主界面显示引导卡片，不再是一片空白

### 许可证说明

- Spine Runtimes License 与 AGPL-3.0 不兼容，`assets/spine-webgl.js` 单独按它授权、
  不属于本项目 AGPL 范围；再分发时必须附带许可证与版权声明（已随 APK 打包）
- `THIRD-PARTY.md` 重写：逐项标注许可证、仓库内文件路径与许可证原文位置

### 版本号

`versionCode` 10000 → 10001，可直接覆盖安装。

---

## [1.0.0] - 2026-12-21

首个正式版。从 `0.9.0-alpha` 毕业。

### 新增

- **调试版 APK**：每个 Release 附带 `-debug` 包，包名 `com.laevatain.aster.debug`，
  可与正式版共存。开启 `android:debuggable` 和 WebView 远程调试，
  方便有电脑的用户用 `adb logcat` / `chrome://inspect` 排查问题
- **下载徽章与入口**：README 顶部补了版本 / 下载量 / 许可证徽章和下载链接
- **社区文档**：`AUTHORS`、`CODE_OF_CONDUCT.md`、`SECURITY.md`、
  `FAQ.md`、Issue / PR 模板
- **`network_security_config.xml`**：默认禁止明文流量，只放行本机调试地址

### 变更

- 四语言 `app_subtitle` 去掉「Alpha」字样（正式版了）
- README 版本号规则补充「正式版」与「预发布」两种形式
- 文档示例版本号统一到 `1.0.0`
- 截图更新为 v1.0.0 实机截图（含 v1.0.0 副标题）

### 修复

- **从文件导入 7z / rar / tar 全部失效**（Critical）—— 临时文件名丢了扩展名
  被当成 zip 解析，只有 `.zip` 侥幸能用。新增 `ArchiveExtractor.archiveExt()`，
  双段扩展（`.tar.gz` 等）整体保留
- **内置预览图偏左上** —— 与手动生成的居中算法不一致。按 `PreviewService.save()`
  的算法重排全部 15 张；缩放系数加上限 1.0，只缩小不放大
- 从文件导入的临时文件永不删除（`finally` 里是空语句）
- WebView 四项危险开关全关（页面走 `https://aster.local/` 拦截，从不用 `file://`）
- 补 `shouldOverrideUrlLoading` 导航白名单
- 导入校验收紧为只接受 https
- AboutActivity 三处硬编码颜色（深色模式下分割线变亮白线）
- RepoDir 撞上 GitHub API 限流时给出明确提示
- 删除死代码 120 行（`PetHtml.build()` 系列、`Lang.applyToResources()`）

### 版本号

`versionCode` 从 alpha.32 的 `928` 升到 **`10000`**，可直接覆盖安装。

---

## [0.9.0-alpha.32] - 2026-12-21

- **修复**：内置预览图偏左上，与手动生成的居中不一致
  - 按 `PreviewService.save()` 的算法重排全部 15 张内置预览图
  - 缩放系数上限 1.0，只缩小不放大（原来会被硬拉大导致锯齿）
  - `PreviewService.save()` 同步加上同样的上限

## [0.9.0-alpha.31] - 2026-12-21

代码体检 8 项修复（安全 + 正确性）。

- **Critical**：从文件导入 7z / rar / tar 全部失效（扩展名被 sanitize 掉）
- **Major**：导入临时文件泄漏；WebView 危险开关；缺导航白名单；缺 network security config
- **Minor**：AboutActivity 硬编码颜色；RepoDir 限流静默失败；死代码 120 行

## [0.9.0-alpha.30] - 2026-12-21

- **修复**：导入模型不自动生成缩略图（`ensureBuiltinPreviews` 只遍历 `BUILTIN`）
- 缩略图文件名加短 hash 后缀，避免长 id 撞名
- 新增 `ModelStore.hasRealPreview()` 判断「有没有真正的缩略图」

## [0.9.0-alpha.29] - 2026-12-21

- 老模型名称自动迁移（`build_char_128_plosis` → 白面鸮），不用重新导入
- PreviewService 的 onReady / onError 都记入 `PREVIEW` 日志

## [0.9.0-alpha.28] - 2026-12-21

- 离屏窗口从 1x1 + alpha=0 改为 320x400dp + alpha=0.01（1x1 画不出模型）
- 加 12 秒硬超时，避免队列永久卡死
- 生成失败用贴图兜底
- 「已是最新版本」从 AlertDialog 改为 Toast
- 导入模型自动识别角色名

## [0.9.0-alpha.27] - 2026-12-21

- **修复闪退**：`PreviewService` 用 `startForegroundService()` 却没
  `startForeground()` → `ForegroundServiceDidNotStartInTimeException`
- 短任务改用 `startService()`
- `onStartCommand` 首行加 `ensureForeground()` 兜底
- 预览请求合并为批量

## [0.9.0-alpha.26] - 2026-12-21

大版本更新。

- **多语言**：简体中文 / 繁體中文 / English / 日本語
- **深色模式**：`values-night/` 整套配色
- **崩溃捕获**：全局 `UncaughtExceptionHandler`
- **搜索 / 最近排序 / 批量管理**
- **定时自动隐藏**（支持跨零点）
- 缩略图 LRU 缓存
- `allowBackup=false`

## [0.9.0-alpha.25] - 2026-12-21

- 新增 Gitee 镜像源（下载优先级最高）

## [0.9.0-alpha.24] - 2026-12-21

- GitHub 下载自动镜像回退（jsDelivr 三节点 → gh-proxy）

## [0.9.0-alpha.23] - 2026-12-21

- 填入 QQ 群号，文档补充交流渠道

## [0.9.0-alpha.22] - 2026-12-21

- 检查更新 + 关于页面
- 应用名去掉空格

## [0.9.0-alpha.21] - 2026-12-21

- 内置 7 个新干员模型
- 窗口随动作调整
- 人脸追踪延迟启动

## [0.9.0-alpha.20] - 2026-12-20

- **修复**：文件名含 `#` 时纹理加载失败

---

## 更早的版本

`0.9.0-alpha.19` 及更早没有打 tag，也没有保留 Release。
仓库的 [commit 历史](https://github.com/Leiwanting/AsterPets/commits/main)
里能看到完整演变过程。
