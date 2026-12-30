# CH9329F + CH343 安卓传书助手 (Gemini → 麒麟 V10)

将安卓手机上 Gemini 生成的**中文、英文与代码**，通过 **CH343 + CH9329F** 串口键鼠控制线，无损传输到安装了搜狗输入法的**麒麟 V10 系统**。

## 核心特性
- **原生支持 CH343**（USB CDC-ACM）及 CH340 / CH9102 / CP210x / FTDI。
- **Gemini 一键分享**：在 Gemini 中点击「分享」→ 选择 **CH9329 HID 传书**，或复制后点「读剪贴板」。
- **100% 无损 Base64 通道**：自动 UTF-8 → Base64 并按 **76 列自动换行**（绕过 Linux 终端 4095 字节单行缓冲限制），结尾自动发 `Enter + Ctrl+D` 触发解码写入剪贴板。
- **自动防 CapsLock 错乱**：发送前通过 CH9329 `CMD=0x01` 自动查询目标电脑大小写锁定状态，若开启则自动关闭。
- **纯 HID 盲打兜底**：无终端环境下支持英文直接打字 + 中文走 Linux `Ctrl+Shift+U` Unicode 输入。
- **防熄屏 & 紧急停止防卡键**：传输期间保持亮屏，点击「紧急停止」自动补发全键释放帧。

---

## 一、如何编译安装 APK

### 方式 1：使用 Android Studio（本地编译）
1. 用 Android Studio（Ladybug / 2024.2+）打开本项目目录。
2. 等待 Gradle Sync 完成（首次同步会从 JitPack 拉取 `usb-serial-for-android:3.8.0`）。
3. 连接手机或点击菜单 `Build → Build Bundle(s) / APK(s) → Build APK(s)`，将生成的 `app-debug.apk` 安装到安卓手机。

### 方式 2：不想装 Android Studio（GitHub Actions 云端编译）
1. 将本项目推送到你的 GitHub 仓库（仓库内已附带 `.github/workflows/build-apk.yml`）。
2. 在 GitHub 仓库页面的 **Actions** 标签页中等待约 2 分钟，直接在 Artifacts 里下载 `CH9329HidSender-debug-apk` 即可安装到手机。

---

## 二、使用步骤（推荐 Base64 通道模式）

### 1. 硬件连接
- **CH343 端** → 插入安卓手机 Type-C 口（OPPO / vivo / 一加等手机请在系统设置中开启 **OTG 供电**）。
- **CH9329F 端** → 插入麒麟 V10 电脑的 USB 口（免驱识别为标准键盘鼠标）。

### 2. 麒麟 V10 端启动接收
打开麒麟 V10 终端，**将搜狗输入法切换为英文状态**，然后运行随项目附带的脚本：
```bash
chmod +x kylin_v10_receiver.sh
./kylin_v10_receiver.sh
```
*(或者直接把脚本核心的一行命令贴到终端里运行：`while true; do base64 -d | xclip -selection clipboard && echo "OK"; done`)*

### 3. 安卓手机端一键发送
1. 打开 App，点击 **连接**（确认 USB 授权，默认波特率 `9600`；若已用 CH9329CFG 改成高速模式则选 `115200`）。
2. 在 Gemini 中复制或「分享」生成的文章/代码到本 App。
3. 确认麒麟 V10 的光标停在刚才打开的终端窗口内（英文输入法），点击手机上的 **开始传输**。
4. 传输完成后，切到麒麟 V10 的 WPS、VSCode、微信或浏览器里按 **`Ctrl + V`** 即可直接粘贴完美排版的中英文与代码！
