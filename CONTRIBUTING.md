# 贡献指南

感谢你对 AsterPets 的关注！这里说明如何提交问题、参与开发。

## 交流渠道

- **QQ 群**：858520095
- **Telegram**：https://t.me/AsterPets
- **GitHub Issues**：适合记录可追踪的 bug 和功能请求

日常讨论、使用问题建议走群，具体 bug 建议提 issue（方便检索和跟进）。

## 提交 Issue

提 issue 前请先搜索是否已有相同问题。

**报告 Bug 时请附上：**

1. 设备型号与系统版本（如 HUAWEI P40 / HarmonyOS 4.2）
2. App 版本号（抽屉 →「关于」可查看）
3. **运行日志**：抽屉 →「查看日志」，点「暂停」后复制相关内容
4. 复现步骤

日志是最关键的。没有日志的问题通常无法定位。

### 安全问题请勿公开提 issue

如果是安全漏洞，请按 [SECURITY.md](SECURITY.md) 里的方式私下联系维护者，
不要在公开 issue 里描述细节。

### 行为准则

参与本项目即表示你同意遵守 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。

## 开发

### 环境要求

- JDK 17+
- Android SDK（platform 33、build-tools 34+）
- Bash

### 构建

```bash
bash tools/fetch-deps.sh   # 下载依赖
echo "1.1.0" > VERSION
bash build.sh
```

产物在 `build/Aster-v1.1.0.apk`。

### 代码结构

```
src/com/laevatain/aster/
├── MainActivity        主界面：模型列表 + 抽屉 + 导入面板
├── AboutActivity       关于页面
├── PetService          悬浮窗服务（透明 WebView）
├── PreviewService      离屏渲染生成缩略图
├── Updater             版本检查
├── PetHtml             生成渲染页（资源内嵌策略）
├── PetWebClient        拦截请求，从文件系统提供资源
├── Model / ModelStore  模型元数据与存储
├── Downloader / ArchiveExtractor / ModelDetector / ModelImporter
├── AssetIndex          资源索引
└── Prefs / LogCat / ToastUtil
```

### 渲染层

`assets/pet.html` 是核心。Spine 与 Live2D 两套路径都在这一个文件里，通过 `CFG.kind` 分支。

改渲染逻辑时注意：

- 页面通过 `https://aster.local/` 加载，资源由 `PetWebClient` 提供
- 小文件内嵌 base64，大纹理走 `res/` 路径
- JS 通过 `AsterNative.xxx()` 调原生，**这些方法名不能被混淆**（见 `proguard-rules.pro`）

### 提交 PR

- 一个 PR 只做一件事
- 提交信息说明「为什么改」而不只是「改了什么」
- 涉及渲染的改动请附截图或日志

## 模型资源

**请勿提交版权不明的模型资源。** 内置明日方舟模型版权归鹰角网络，仅限非商业使用；Live2D 示例模型许可禁止再分发，不要提交。

如果你想加模型，建议：
- 用「下载导入」功能自己加载
- 或提 issue 说明来源与授权情况

## 许可证

贡献的代码将以 [AGPL-3.0-only](LICENSE) 授权。
