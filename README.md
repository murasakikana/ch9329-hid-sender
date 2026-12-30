# CH9329F + CH343 安卓 HID 传书助手 (GOA输出源 → 通用Linux)

基于 **CH343 + CH9329F** 双芯片 USB 串口转标准 HID 控制线的跨端文本与代码传输工具。适用于离线运维、无网络/物理隔离环境、工控机/服务器终端调试、以及从移动端 **GOA输出源** 或任意剪贴板向 **通用Linux** 主机无损输入中文、英文与代码片段等多种场景。

## 核心特性
- **即插即用免驱**：目标端识别为标准 USB HID 键鼠，适配主流通用Linux发行版（X11 / Wayland 桌面与 TTY 终端）。
- **原生支持 CH343**：基于 USB CDC-ACM 识别 CH343，同时兼容 CH340 / CH9102 / CP210x / FTDI。
- **多源便捷输入**：支持在 **GOA输出源** 或任意安卓应用中点击「分享」→ 选择 **CH9329 HID 传书**，或复制后一键「读剪贴板」。
- **100% 无损 Base64 通道**：自动 UTF-8 → Base64 并按 **76 列自动换行**（绕过 Linux 终端 4095 字节单行缓冲限制），结尾自动发 `Enter + Ctrl+D` 触发解码写入剪贴板或文件，彻底规避输入法拦截与代码缩进错乱。
- **自动防 CapsLock 错乱**：发送前通过 CH9329 `CMD=0x01` 自动查询目标主机大小写锁定状态，若开启则自动关闭。
- **纯 HID 盲打兜底**：无终端受限环境下支持 ASCII 直接打字 + 非 ASCII 字符走 Linux `Ctrl+Shift+U` Unicode 十六进制输入。
- **防熄屏 & 紧急停止防卡键**：传输期间保持亮屏，点击「紧急停止」自动补发全键释放帧。

---

## 一、如何编译安装 APK

### 方式 1：使用 Android Studio（本地编译）
1. 用 Android Studio（Ladybug / 2024.2+）打开本项目目录。
2. 等待 Gradle Sync 完成（首次同步会从 JitPack 拉取 `usb-serial-for-android:3.8.0`）。
3. 点击菜单 `Build → Build Bundle(s) / APK(s) → Build APK(s)`，将生成的 `app-debug.apk` 安装到安卓手机。

### 方式 2：GitHub Actions 云端自动编译
1. 推送代码到 GitHub 后，`.github/workflows/build-apk.yml` 会自动触发编译。
2. 在仓库 **Actions** 页面等待约 2 分钟，直接在底部 Artifacts 下载 `CH9329HidSender-debug-apk` 即可安装到手机。

---

## 二、使用步骤（推荐 Base64 通道模式）

### 1. 硬件连接
- **CH343 端** → 插入安卓手机 Type-C 口（部分品牌手机需在系统设置中开启 **OTG 供电**）。
- **CH9329F 端** → 插入目标通用Linux主机的 USB 口（免驱识别为标准键鼠）。

### 2. 通用Linux 端启动接收
打开终端，**确保输入法处于英文状态**，运行附带的接收脚本：
```bash
chmod +x linux_receiver.sh
./linux_receiver.sh
```
*(或直接运行一行命令：`while true; do base64 -d | xclip -selection clipboard && echo "OK"; done`)*

### 3. 安卓手机端一键发送
1. 打开 App，点击 **连接**（允许 USB 权限，默认波特率 `9600`；若芯片已改为高速模式则选 `115200`）。
2. 从 **GOA输出源** 或其他应用复制/分享文本或代码到本 App。
3. 确认通用Linux终端处于焦点状态，点击 **开始传输**；完成后在任意编辑器/浏览器中按 **`Ctrl + V`** 粘贴即可。
