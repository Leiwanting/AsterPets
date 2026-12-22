# 许可证文件索引

本目录存放 AsterPets 所用第三方组件**必须随再分发一起提供**的许可证全文与声明。
每个文件对应的组件与用途见仓库根目录的 [`THIRD-PARTY.md`](../THIRD-PARTY.md)。

| 文件 | 组件 | 许可证 | 对应仓库内文件 |
|---|---|---|---|
| `Spine-Runtimes-License-Agreement.txt` | Spine Runtimes 3.8 | Spine Runtimes License Agreement | `assets/spine-webgl.js` |
| `MIT-PixiJS.txt` | PixiJS 6.5.10 | MIT | `assets/l2d/pixi.min.js` |
| `MIT-pixi-live2d-display.txt` | pixi-live2d-display 0.4.0 | MIT | `assets/l2d/cubism4.min.js` |
| `Live2D-Cubism-Core-NOTICE.txt` | Live2D Cubism Core 5.1 | Live2D Proprietary Software License Agreement（Redistributable Code） | `assets/l2d/live2dcubismcore.min.js` |
| `UnRAR-License.txt` | junrar 7.x | UnRAR License | `libs/junrar-android.jar`（构建时从 Maven 拉取） |

## 关于 Apache-2.0 / MIT 组件

Apache Commons Compress 1.12、XZ for Java 1.9、SLF4J 1.7.36、MediaPipe FaceLandmarker
（Apache 2.0）等组件的许可证随组件自身分发（jar / npm 包内带 `LICENSE`、`NOTICE`），
此处不重复存放；组件清单与版本见 `THIRD-PARTY.md`。

## 关于模型素材

- **内置 12 个明日方舟 Spine 模型**（`assets/models/`）：版权归 **鹰角网络（Hypergryph）** 所有。
  上游 Ark-Models 的版权声明只禁止**商业用途**、未禁止再分发，故按「非商业 + 署名」内置。
- **不内置 Live2D 官方示例模型**（Hiyori / Mao / 初音未来）：Live2D Free Material License
  4.1.1 条为 **No Redistribution**，明文禁止再分发。
- 用户导入的模型仅存在于用户设备本地（`files/models/`），不随本仓库或 APK 分发。

详见 [`THIRD-PARTY.md`](../THIRD-PARTY.md) 的「模型资源」一节。
