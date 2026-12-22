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

**本仓库不包含任何模型素材**（`.skel` / `.atlas` / `.moc3` / 模型贴图）。

- 明日方舟等游戏模型：版权归原权利方所有，本仓库不分发、不提供下载链接。
- Live2D 官方示例模型（Hiyori / Mao / 初音未来）：受 Live2D Free Material License
  约束，其 4.1.1 条为 **No Redistribution**，本仓库不分发。

用户导入的模型仅存在于用户设备本地（`files/models/`），不随本仓库或 APK 分发。
