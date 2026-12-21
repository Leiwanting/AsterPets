# 第三方许可证

AsterPets 使用了以下开源项目与资源。完整许可证文本请见各项目仓库。

## 渲染引擎

| 项目 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| [spine-webgl](http://esotericsoftware.com/) | 3.8 | Spine Runtimes License | Spine 骨骼动画渲染 |
| [PixiJS](https://pixijs.com/) | 6.5.10 | MIT | 2D WebGL 渲染 |
| [Live2D Cubism SDK for Web](https://www.live2d.com/) | 5.1 | Live2D Proprietary Software License | Live2D 运行时 |
| [pixi-live2d-display](https://github.com/guansss/pixi-live2d-display) | 0.4.0 | MIT | Live2D 与 Pixi 桥接 |

### Spine Runtimes License 说明

Spine 运行时需要有效的 Spine 许可证才能用于商业项目。本项目仅用于学习交流。

### Live2D Cubism SDK 说明

Live2D Cubism SDK 采用 Live2D Proprietary Software License，有独立的授权条款：

- 个人 / 小规模使用可免费
- 年营收超过一定阈值需购买商业授权
- 详见 https://www.live2d.com/eula/live2d-proprietary-software-license-agreement_cn.html

## 人脸追踪

| 项目 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| [MediaPipe](https://mediapipe.dev/) | 0.10.x | Apache 2.0 | FaceLandmarker 人脸关键点检测 |

包含的文件：
- `assets/face/vision_bundle.mjs`
- `assets/face/vision_wasm_internal.js`
- `assets/face/vision_wasm_internal.wasm`
- `assets/face/face_landmarker.task`

## 解压

| 项目 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| [Apache Commons Compress](https://commons.apache.org/proper/commons-compress/) | 1.12 | Apache 2.0 | zip / 7z / tar / gz / bz2 / xz |
| [junrar](https://github.com/junrar/junrar) | 7.x | UnRAR License | RAR / RAR5 |
| [XZ for Java](https://tukaani.org/xz/java.html) | 1.9 | Public Domain | xz 解压 |
| [SLF4J](https://www.slf4j.org/) | 1.7.36 | MIT | Commons Compress 日志接口 |

### UnRAR License 说明

junrar 的 UnRAR License 禁止用该代码重新实现 RAR 压缩算法（解压不受限）。

## 模型资源

| 来源 | 版权 |
|---|---|
| 明日方舟 Spine 模型 | © 鹰角网络（Hypergryph） |
| Hiyori | © Live2D Inc. |
| 初音未来 | © Crypton Future Media |
| Mao | 版权归原作者 |

**这些资源仅用于学习交流，请勿商用。** 本项目与上述公司无任何关联。

## 字体与图标

- 图标：Material Design Icons（Apache 2.0），已转为 vector drawable
- 字体：系统默认字体
