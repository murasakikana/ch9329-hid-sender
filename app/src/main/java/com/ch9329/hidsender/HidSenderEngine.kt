package com.ch9329.hidsender

import android.util.Base64
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.nio.charset.StandardCharsets

/**
 * HID 发送引擎：
 * 1. Base64 剪贴板通道模式（每 76 字符自动换行，结尾发送 Enter + Ctrl+D）
 * 2. 纯 HID 盲打模式（ASCII 直接发键码，中文等非 ASCII 走 Linux Ctrl+Shift+U Unicode 输入）
 */
class HidSenderEngine(private val usbManager: UsbSerialManager) {

    enum class SendMode {
        /** 配合通用Linux终端 base64 -d | xclip 常驻脚本（最稳，100%无损） */
        BASE64_STREAM,

        /** 自动先在终端敲入 base64 -d | xclip 命令，再敲入数据与 Ctrl+D */
        BASE64_WITH_COMMAND,

        /** 免终端纯输入框盲打（中文使用 Linux Ctrl+Shift+U Unicode 输入） */
        DIRECT_HID_UNICODE
    }

    data class SendConfig(
        val mode: SendMode = SendMode.BASE64_STREAM,
        val keyDelayMs: Long = 10L,
        val autoFixCapsLock: Boolean = true,
        val unicodeDelayMs: Long = 35L
    )

    data class Progress(
        val current: Int,
        val total: Int,
        val message: String
    )

    /**
     * 查询 CH9329 芯片信息（可用于检测 USB 连接与 CapsLock 状态）
     */
    suspend fun queryChipInfo(): Ch9329Protocol.ChipInfo? {
        usbManager.drainInput()
        usbManager.write(Ch9329Protocol.buildGetInfoFrame())
        delay(40)
        val buf = ByteArray(64)
        val len = usbManager.read(buf, 200)
        if (len <= 0) return null
        return Ch9329Protocol.parseGetInfoResponse(buf, len)
    }

    /**
     * 发送单个按键（按下 + 释放）
     */
    suspend fun sendKeyStroke(modifier: Byte, keyCode: Byte, delayMs: Long) {
        currentCoroutineContext().ensureActive()
        usbManager.write(Ch9329Protocol.buildKeyPressFrame(modifier, keyCode))
        delay(delayMs.coerceAtLeast(3L))
        usbManager.write(Ch9329Protocol.KEY_RELEASE_FRAME)
        delay(delayMs.coerceAtLeast(3L))
    }

    /**
     * 发送 Ctrl+D (Linux 终端 EOF)
     */
    suspend fun sendCtrlD(delayMs: Long = 15L) {
        // 'd' -> 0x07
        sendKeyStroke(Ch9329Protocol.MOD_LCTRL, 0x07, delayMs)
    }

    /**
     * 切换 CapsLock
     */
    suspend fun toggleCapsLock(delayMs: Long = 20L) {
        sendKeyStroke(Ch9329Protocol.MOD_NONE, Ch9329Protocol.KEY_CAPSLOCK, delayMs)
    }

    /**
     * 执行完整文本发送
     */
    suspend fun sendText(
        rawText: String,
        config: SendConfig,
        onLog: (String) -> Unit,
        onProgress: (Progress) -> Unit
    ) {
        if (rawText.isEmpty()) return

        // 1. 发送前自动检测并关闭 CapsLock，避免大小写反转导致 Base64 解码失败
        if (config.autoFixCapsLock) {
            val info = queryChipInfo()
            if (info != null) {
                if (!info.usbConnected) {
                    onLog("⚠️ CH9329 提示另一端 USB 未连接目标主机，请检查通用Linux端接口")
                }
                if (info.capsLockOn) {
                    onLog("检测到目标电脑 CapsLock 已开启，自动关闭...")
                    toggleCapsLock()
                    delay(80)
                }
            }
        }

        // 统一换行符为 LF
        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")

        when (config.mode) {
            SendMode.BASE64_STREAM -> {
                sendBase64Payload(
                    text = normalized,
                    prependCommand = false,
                    config = config,
                    onLog = onLog,
                    onProgress = onProgress
                )
            }

            SendMode.BASE64_WITH_COMMAND -> {
                sendBase64Payload(
                    text = normalized,
                    prependCommand = true,
                    config = config,
                    onLog = onLog,
                    onProgress = onProgress
                )
            }

            SendMode.DIRECT_HID_UNICODE -> {
                sendDirectHidUnicode(
                    text = normalized,
                    config = config,
                    onLog = onLog,
                    onProgress = onProgress
                )
            }
        }
    }

    private suspend fun sendBase64Payload(
        text: String,
        prependCommand: Boolean,
        config: SendConfig,
        onLog: (String) -> Unit,
        onProgress: (Progress) -> Unit
    ) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        val rawB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        // 每 76 字符插入一个换行，彻底绕过 Linux TTY 4095 字节单行缓冲限制
        val wrappedB64 = rawB64.chunked(76).joinToString("\n")

        val commandPrefix = if (prependCommand) {
            "base64 -d | xclip -selection clipboard\n"
        } else {
            ""
        }

        val fullAscii = commandPrefix + wrappedB64 + "\n"
        val total = fullAscii.length

        onLog("Base64 编码完成：原文 ${text.length} 字符 -> 传输 $total 字符（已按76列自动换行）")

        for (i in fullAscii.indices) {
            val ch = fullAscii[i]
            val stroke = Ch9329Protocol.charToKeyStroke(ch)
            if (stroke != null) {
                sendKeyStroke(stroke.modifier, stroke.keyCode, config.keyDelayMs)
                // 换行后略微多等一下，给终端处理行缓冲留余量
                if (ch == '\n') {
                    delay((config.keyDelayMs * 2).coerceAtLeast(25L))
                }
            }
            if (i % 10 == 0 || i == total - 1) {
                onProgress(Progress(i + 1, total, "正在传输 ${i + 1} / $total"))
            }
        }

        // 发送 Ctrl+D 结束标准输入，触发 base64 -d 解码写入剪贴板
        delay(60)
        sendCtrlD(20L)
        onLog("已发送 Ctrl+D 结束信号，通用Linux剪贴板已就绪（直接 Ctrl+V 粘贴）")
    }

    private suspend fun sendDirectHidUnicode(
        text: String,
        config: SendConfig,
        onLog: (String) -> Unit,
        onProgress: (Progress) -> Unit
    ) {
        val codePoints = text.codePoints().toArray()
        val total = codePoints.size
        onLog("纯 HID 盲打模式：共 $total 个字符（请确保通用Linux当前处于英文输入法）")

        for (i in codePoints.indices) {
            val cp = codePoints[i]
            if (cp in 0..127) {
                val stroke = Ch9329Protocol.charToKeyStroke(cp.toChar())
                if (stroke != null) {
                    sendKeyStroke(stroke.modifier, stroke.keyCode, config.keyDelayMs)
                }
            } else {
                // Linux GTK / Qt / Fcitx 原生 Unicode 输入: Ctrl+Shift+U -> hex -> Space
                val ctrlShift = (Ch9329Protocol.MOD_LCTRL.toInt() or Ch9329Protocol.MOD_LSHIFT.toInt()).toByte()
                // 'u' -> 0x18
                sendKeyStroke(ctrlShift, 0x18, config.keyDelayMs)
                delay(config.unicodeDelayMs)

                val hex = cp.toString(16).lowercase()
                for (h in hex) {
                    val stroke = Ch9329Protocol.charToKeyStroke(h)
                    if (stroke != null) {
                        sendKeyStroke(stroke.modifier, stroke.keyCode, config.keyDelayMs)
                    }
                }
                delay(config.unicodeDelayMs)
                sendKeyStroke(Ch9329Protocol.MOD_NONE, Ch9329Protocol.KEY_SPACE, config.keyDelayMs)
                delay(config.unicodeDelayMs)
            }

            if (i % 5 == 0 || i == total - 1) {
                onProgress(Progress(i + 1, total, "正在盲打 ${i + 1} / $total"))
            }
        }
        onLog("纯 HID 盲打完成")
    }
}
