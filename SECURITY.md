# 安全策略

## 报告漏洞

**请不要在公开 issue 里报告安全问题。**

请通过以下方式私下联系维护者：

- **Email**：3660221094@qq.com
- **QQ 群**：858520095（私聊群主）
- **Telegram**：https://t.me/AsterPets

邮件标题建议以 `[AsterPets Security]` 开头。请尽量包含：

1. 问题描述与影响范围
2. 复现步骤（越具体越好）
3. 受影响的版本号（抽屉 →「关于」可查看）
4. 如果是 App 内问题，附上日志（抽屉 →「查看日志」）
5. 如果有 PoC，可以附上

**我们会在收到后尽快确认并回复**，修复后会在 Release 说明里致谢
（除非你希望匿名）。

## 支持范围

| 版本 | 是否接收安全报告 |
|---|---|
| 最新正式版（当前 1.0.1） | ✅ |
| 较旧的正式版 | 仅当问题在新版仍未修复时 |
| alpha / beta 预发布 | ✅（可能被合并到下一版处理） |
| 已停止维护的分支 | ❌ |

## 安全模型

理解本项目的攻击面有助于判断什么是真正的安全问题：

**本应用没有后端、没有账号、没有云同步。** 所有数据都在本机：

| 数据 | 位置 |
|---|---|
| 模型文件 | `files/models/` |
| 缩略图 | `files/previews/` |
| 日志 | `files/aster.log`（上限 512KB） |
| 崩溃记录 | `files/last_crash.txt` |
| 设置 | `SharedPreferences` |

主要的外部输入只有三处：

1. **模型下载** —— 用户粘贴 URL，App 下载并解压
2. **模型渲染** —— WebView 加载本地页面 `https://aster.local/`
3. **摄像头** —— 仅 Live2D 人脸追踪时使用，且需用户显式授权

### 已做的防护

- **解压防路径穿越**：`ArchiveExtractor.safeName()` 会拦掉 `../`、
  绝对路径、`..` 开头的条目
- **WebView 沙箱**：页面只从 `https://aster.local/` 加载，由
  `PetWebClient` 拦截并做 `getCanonicalPath()` 校验防止目录穿越
- **WebView 关闭危险开关**：`setAllowFileAccess(false)`、
  `setAllowContentAccess(false)`、`setAllowUniversalAccessFromFileURLs(false)`、
  `setAllowFileAccessFromFileURLs(false)`
- **导航白名单**：`shouldOverrideUrlLoading` 只放行 `aster.local`
- **禁止明文流量**：`network_security_config.xml` 默认
  `cleartextTrafficPermitted="false"`，只放行本机调试地址
- **不混淆**：`-dontobfuscate`，崩溃堆栈保持可读
- **`allowBackup=false`**：避免系统备份带走用户数据
- **不静默安装**：更新检查只跳浏览器，不申请 `REQUEST_INSTALL_PACKAGES`

### 已知的设计取舍

这些是**有意为之**，不算漏洞，但值得了解：

- **`WebView.addJavascriptInterface` 是开启的** —— 渲染页需要通过
  `AsterNative` 回调原生（`onReady` / `onState` / `onError` 等）。
  因为页面内容完全由 App 自己生成（`PetHtml`），且导航被限制在
  `aster.local` 内，所以风险面可控。**如果你的威胁模型需要防御
  恶意模型文件**，请报告，我们会评估。
- **模型文件来自用户指定的 URL** —— App 不验证模型来源。下载的
  压缩包会被解压并渲染，这是功能本身。
- **`SYSTEM_ALERT_WINDOW` 权限** —— 悬浮窗是桌宠的核心功能，
  必须申请。用户需在系统设置里手动授予。

### 不在范围内的报告

- 需要设备已 root 或已被物理接触的攻击
- 用户自己粘贴的恶意模型文件导致的问题（除非涉及 App 的防护被绕过）
- 第三方依赖的上游漏洞（请直接报告给上游；如果影响到本项目，我们也会跟进）
- 社会工程学攻击

## 致谢

感谢所有负责任地披露漏洞的研究者。
