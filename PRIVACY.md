# DuoShell Privacy Policy / DuoShell 隐私政策

Last updated / 更新日期：2026-12-03

---

## English

DuoShell is a local-first Android SSH terminal client. Protecting your credentials, terminal sessions, and personal privacy is a foundational design principle.

### 1. Local-First Data & SSH Credential Vault
- Saved SSH host profiles, passphrases, passwords, and private keys are stored strictly on your device.
- Sensitive credentials are encrypted locally using the Android Keystore (`AES-256-GCM`) and are never uploaded to any developer-operated server.
- Network connections are made only directly between your device and the SSH/SFTP hosts you explicitly configure and initiate.

### 2. Zero Ads & Zero Developer Telemetry
- DuoShell contains **no advertising SDKs**, **no behavioral analytics**, and **no background telemetry**.
- We do not collect, sell, or share crash logs, keystroke content, terminal output, or host inventories.

### 3. Microphone & Voice Input (`RECORD_AUDIO`)
- Microphone access is never requested at app launch. It is requested strictly on demand when you actively tap a voice input trigger.
- In offline speech mode, audio is processed locally on your device using downloaded ASR models.
- If you explicitly choose an online speech recognition service, audio is transmitted solely to the speech provider / Android system recognition service required to transcribe your speech.

### 4. On-Demand Model Downloads
- Optional handwriting OCR and offline speech models are data weights downloaded only when you explicitly start a download in IME settings.
- DuoShell never downloads or executes dynamic executable code at runtime.

### 5. Background Keep-Alive & Notifications
- Foreground service (`dataSync`), wake lock, and notification permissions are used solely to keep active SSH sessions alive in the background according to your selected power mode, with a visible ongoing status notification.

### 6. Data Control & Deletion
- You can delete any saved SSH host, key, or local IME learning history inside the app at any time.
- Uninstalling DuoShell permanently removes all locally stored application data and Keystore-encrypted credentials from your device.

---

## 简体中文

DuoShell 是一款本地优先（Local-First）的 Android SSH 终端客户端。保护您的服务器凭证、终端会话内容与个人隐私是本应用的核心设计原则。

### 1. 本地优先存储与 SSH 密钥保险库
- 您保存的 SSH 主机配置、密码、口令与私钥仅保存在您自己的设备本地。
- 敏感凭证通过系统硬件级 Android Keystore（`AES-256-GCM`）在本地加密保存，**绝不上传至任何开发者服务器**。
- 网络通信仅在您的设备与您亲自配置并发起的 SSH/SFTP 目标主机之间直接建立。

### 2. 零广告与零行为追踪
- DuoShell **不包含任何广告 SDK**、**不含第三方统计分析 SDK**，也**不采集后台遥测数据**。
- 我们不会收集、出售或共享您的按键内容、终端屏幕输出或主机列表。

### 3. 麦克风与语音输入权限（`RECORD_AUDIO`）
- 应用启动时不会主动索取麦克风权限；仅当您手动点击语音输入功能时，才会按需申请。
- 使用离线语音识别模式时，音频完全在您的设备本地完成识别。
- 若您主动切换为在线语音模式，音频仅会发送至完成语音转写所需的系统识别服务或您指定的在线语音服务。

### 4. 按需下载模型权重
- 手写识别（OCR）与离线语音识别模型为可选的数据权重文件，仅在您于输入法设置中主动点击下载时才会获取。
- DuoShell 不会在运行时动态下载或执行任何可执行程序代码。

### 5. 后台保活与通知权限
- 前台服务（`dataSync`）、唤醒锁与通知权限仅用于在您开启后台保活策略时维持活跃的 SSH 连接，并在系统通知栏向您提供清晰可见的运行状态提示。

### 6. 数据自主控制与彻底清除
- 您随时可以在应用内删除已保存的 SSH 主机、私钥或本地输入法学习词库，或一键重置默认设置。
- 卸载 DuoShell 即可从设备上彻底清除所有本地应用数据及加密凭证。
