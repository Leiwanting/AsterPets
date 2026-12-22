# 第三方许可证

AsterPets 本身以 **AGPL-3.0-only** 发布（见 [`LICENSE`](LICENSE)），但其中包含的第三方组件
分别遵循各自的许可证。下表列出全部第三方组件、版本与许可证。

**必须随再分发一起提供的许可证原文都在 [`licenses/`](licenses/) 目录里**，
构建时也会一并打进 APK 的 `assets/licenses/`，应用内「关于 → 第三方许可证 → 查看详情」可直接阅读。

---

## 渲染引擎

| 项目 | 版本 | 许可证 | 用途 | 仓库内文件 | 许可证原文 |
|---|---|---|---|---|---|
| [Spine Runtimes](http://esotericsoftware.com/) | 3.8 | Spine Runtimes License Agreement | Spine 骨骼动画渲染 | `assets/spine-webgl.js` | [`licenses/Spine-Runtimes-License-Agreement.txt`](licenses/Spine-Runtimes-License-Agreement.txt) |
| [PixiJS](https://pixijs.com/) | 6.5.10 | MIT | 2D WebGL 渲染 | `assets/l2d/pixi.min.js` | [`licenses/MIT-PixiJS.txt`](licenses/MIT-PixiJS.txt) |
| [Live2D Cubism Core](https://www.live2d.com/) | 5.1 | Live2D Proprietary Software License Agreement（Redistributable Code） | Live2D 运行时（Core） | `assets/l2d/live2dcubismcore.min.js` | [`licenses/Live2D-Cubism-Core-NOTICE.txt`](licenses/Live2D-Cubism-Core-NOTICE.txt) |
| [pixi-live2d-display](https://github.com/guansss/pixi-live2d-display) | 0.4.0 | MIT | Live2D 与 Pixi 桥接 | `assets/l2d/cubism4.min.js` | [`licenses/MIT-pixi-live2d-display.txt`](licenses/MIT-pixi-live2d-display.txt) |

### Spine Runtimes License 说明

- Spine Runtimes **不是** AGPL 授权的一部分：官方 FAQ 明确写了
  *"The Spine Runtimes and any derivative works must be released under the Spine Runtimes license.
  They cannot be released under the GPL, LGPL, BSD, MIT, or any other license that would supercede
  the Spine Runtimes license."*，与 AGPL-3.0 直接冲突。因此仓库里 `assets/spine-webgl.js`
  部分按 Spine Runtimes License 单独授权，剩余代码按 AGPL-3.0-only 授权。
- 该协议 (c) 条要求：**再分发时必须在任何形式中包含这份许可证与版权声明** ——
  所以 `assets/spine-webgl.js` 顶部有版权头，`licenses/` 有许可证原文，APK 内也打了副本。
- 该协议 (a) 条要求使用者自己持有 Spine Editor 许可；本项目**不提供** Spine 编辑器，也不分发 skeleton 数据。
- 原作者：© 2013-2026 Esoteric Software LLC。

### Live2D Cubism Core 说明

`assets/l2d/live2dcubismcore.min.js` 是 Live2D Cubism Core（"Redistributable Code"），
文件头保留了 Live2D Inc. 的版权与许可声明，未做任何删改。

- © Live2D Inc.
- 协议：<https://www.live2d.com/eula/live2d-proprietary-software-license-agreement_en.html> ／
  [中文版](https://www.live2d.com/eula/live2d-proprietary-software-license-agreement_cn.html)
- 个人 / 小规模使用可免费；达到一定规模或按特定类目发布需要 Live2D 的「发布许可
  （Publication License）」。本项目仅用于学习交流，**商用前请自行确认是否已满足 Live2D 的授权要求**。

---

## 人脸追踪

| 项目 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| [MediaPipe](https://mediapipe.dev/) | 0.10.x | Apache 2.0 | FaceLandmarker 人脸关键点检测 |

包含的文件：

- `assets/face/vision_bundle.mjs`
- `assets/face/vision_wasm_internal.js`
- `assets/face/vision_wasm_internal.wasm`
- `assets/face/face_landmarker.task`

---

## 解压

| 项目 | 版本 | 许可证 | 用途 | 许可证原文 |
|---|---|---|---|---|
| [Apache Commons Compress](https://commons.apache.org/proper/commons-compress/) | 1.12 | Apache 2.0 | zip / 7z / tar / gz / bz2 / xz | jar 内自带 |
| [junrar](https://github.com/junrar/junrar) | 7.x | UnRAR License | RAR / RAR5 解压 | [`licenses/UnRAR-License.txt`](licenses/UnRAR-License.txt) |
| [XZ for Java](https://tukaani.org/xz/java.html) | 1.9 | Public Domain | xz 解压 | 无要求 |
| [SLF4J](https://www.slf4j.org/) | 1.7.36 | MIT | Commons Compress 日志接口 | jar 内自带 |

### UnRAR License（junrar）说明

junrar 的核心是 Alexander L. Roshal 的 UnRAR 源码，遵循 **UnRAR License**（不是 LGPL / Apache）。

- 第 1 条：RAR 与 UnRAR 的版权归作者 Alexander Roshal 所有。
- 第 2 条：UnRAR 源码可用于任何处理 RAR 归档的软件，**免费且无限制**，
  但**不得用来重新实现 RAR 压缩算法**（该算法为专有）。
  AsterPets 只用 junrar **解压**，不提供任何 RAR 打包/压缩能力，符合该条要求。
- 第 4 条：按 "AS IS" 提供，无任何担保。
- 完整原文见 [`licenses/UnRAR-License.txt`](licenses/UnRAR-License.txt)。

> 说明：`libs/junrar-android.jar` 是按 junrar 源码自行编译的 Android 版本（仓库不提交 jar，
> 构建时自动从 Maven 拉取），属于「modified UnRAR sources」的再分发形式，
> 依据第 2 条在此文档与 [`licenses/UnRAR-License.txt`](licenses/UnRAR-License.txt) 末尾
> 明确声明：**该代码不可用于开发 RAR（WinRAR）兼容的压缩器**。

---

## 模型资源

**本仓库 / APK 不包含任何模型资源** —— 没有 `.skel`、`.atlas`、`.moc3`、`.model3.json`，
也没有对应的贴图。

v1.0.0 之前的版本曾内置 15 个模型，现已全部移除，原因：

- **明日方舟等游戏模型**：版权归原权利方（© 鹰角网络 Hypergryph）所有。
  上游的 Ark-Models / Ark-Pets / arkpets-lite 等项目都明确声明
  「不授予任何游戏素材的再分发或商业使用权」，公开仓库内置 = 再分发，不合规。
- **Live2D 官方示例模型**（Hiyori / Mao / 初音未来）：受 Live2D Free Material License 约束，
  其 4.1.1 条是 **No Redistribution**，1.10 条对 "Redistribute" 的定义包含
  「上传到服务器供第三方访问」，且注明 with or without consideration（免费开源也不例外）。

**现在的做法**：模型全部由用户自行导入（侧栏 → 下载模型），仅保存在用户设备本地
（`files/models/`），不随仓库或 APK 分发。本应用不提供、不引导下载任何受版权保护的模型，
也不会替用户判断模型的授权状态。

---

## 字体与图标

- 图标：Material Design Icons（Apache 2.0），已转为 vector drawable
- 字体：系统默认字体