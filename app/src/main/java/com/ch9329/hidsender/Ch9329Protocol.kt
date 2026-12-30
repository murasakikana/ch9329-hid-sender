package com.ch9329.hidsender

/**
 * CH9329F 串口转 USB HID 协议封装
 * 帧格式: [0x57, 0xAB, ADDR(0x00), CMD, LEN, DATA..., CHECKSUM]
 */
object Ch9329Protocol {

    private const val HEAD_1: Byte = 0x57
    private const val HEAD_2: Byte = 0xAB.toByte()
    private const val ADDR: Byte = 0x00

    const val CMD_GET_INFO: Byte = 0x01
    const val CMD_SEND_KB_GENERAL_DATA: Byte = 0x02

    // 修饰键位掩码
    const val MOD_NONE: Byte = 0x00
    const val MOD_LCTRL: Byte = 0x01
    const val MOD_LSHIFT: Byte = 0x02
    const val MOD_LALT: Byte = 0x04
    const val MOD_LGUI: Byte = 0x08

    // 常用特殊按键 HID Usage ID
    const val KEY_ENTER: Byte = 0x28
    const val KEY_ESC: Byte = 0x29
    const val KEY_BACKSPACE: Byte = 0x2A
    const val KEY_TAB: Byte = 0x2B
    const val KEY_SPACE: Byte = 0x2C
    const val KEY_CAPSLOCK: Byte = 0x39

    data class KeyStroke(val modifier: Byte, val keyCode: Byte)

    data class ChipInfo(
        val version: Int,
        val usbConnected: Boolean,
        val numLockOn: Boolean,
        val capsLockOn: Boolean,
        val scrollLockOn: Boolean
    )

    /**
     * 构造通用 CH9329 协议帧（自动计算校验和）
     */
    fun buildFrame(cmd: Byte, data: ByteArray = ByteArray(0)): ByteArray {
        val frame = ByteArray(6 + data.size)
        frame[0] = HEAD_1
        frame[1] = HEAD_2
        frame[2] = ADDR
        frame[3] = cmd
        frame[4] = data.size.toByte()
        if (data.isNotEmpty()) {
            System.arraycopy(data, 0, frame, 5, data.size)
        }
        var sum = 0
        for (i in 0 until frame.size - 1) {
            sum += frame[i].toInt() and 0xFF
        }
        frame[frame.size - 1] = (sum and 0xFF).toByte()
        return frame
    }

    /**
     * 查询芯片状态帧 (CMD = 0x01): 57 AB 00 01 00 03
     */
    fun buildGetInfoFrame(): ByteArray = buildFrame(CMD_GET_INFO)

    /**
     * 解析 CMD_GET_INFO 返回帧，提取 USB 连接状态及 CapsLock LED 状态
     * 返回格式: 57 AB 00 81 08 [VER] [USB_CONN] [LED_STAT] 00 00 00 00 00 [SUM]
     */
    fun parseGetInfoResponse(buffer: ByteArray, length: Int = buffer.size): ChipInfo? {
        if (length < 14) return null
        for (i in 0..length - 14) {
            if (buffer[i] == HEAD_1 &&
                buffer[i + 1] == HEAD_2 &&
                buffer[i + 3] == 0x81.toByte() &&
                buffer[i + 4] == 0x08.toByte()
            ) {
                var sum = 0
                for (j in i until i + 13) {
                    sum += buffer[j].toInt() and 0xFF
                }
                if ((sum and 0xFF) == (buffer[i + 13].toInt() and 0xFF)) {
                    val version = buffer[i + 5].toInt() and 0xFF
                    val usbConnected = (buffer[i + 6].toInt() and 0xFF) == 0x01
                    val ledStat = buffer[i + 7].toInt() and 0xFF
                    return ChipInfo(
                        version = version,
                        usbConnected = usbConnected,
                        numLockOn = (ledStat and 0x01) != 0,
                        capsLockOn = (ledStat and 0x02) != 0,
                        scrollLockOn = (ledStat and 0x04) != 0
                    )
                }
            }
        }
        return null
    }

    /**
     * 构造普通键盘按下帧 (8 字节标准 HID 报文)
     */
    fun buildKeyPressFrame(modifier: Byte, keyCode: Byte): ByteArray {
        val data = byteArrayOf(modifier, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00)
        return buildFrame(CMD_SEND_KB_GENERAL_DATA, data)
    }

    /**
     * 构造键盘全部释放帧: 57 AB 00 02 08 00 00 00 00 00 00 00 00 0C
     */
    val KEY_RELEASE_FRAME: ByteArray = buildFrame(
        CMD_SEND_KB_GENERAL_DATA,
        ByteArray(8)
    )

    /**
     * 将 ASCII 字符映射为标准 US 键盘 HID (modifier, keyCode)
     */
    fun charToKeyStroke(ch: Char): KeyStroke? {
        return when (ch) {
            in 'a'..'z' -> KeyStroke(MOD_NONE, (0x04 + (ch - 'a')).toByte())
            in 'A'..'Z' -> KeyStroke(MOD_LSHIFT, (0x04 + (ch - 'A')).toByte())
            in '1'..'9' -> KeyStroke(MOD_NONE, (0x1E + (ch - '1')).toByte())
            '0' -> KeyStroke(MOD_NONE, 0x27)
            '\n' -> KeyStroke(MOD_NONE, KEY_ENTER)
            '\t' -> KeyStroke(MOD_NONE, KEY_TAB)
            ' ' -> KeyStroke(MOD_NONE, KEY_SPACE)

            // 无需 Shift 的符号
            '-' -> KeyStroke(MOD_NONE, 0x2D)
            '=' -> KeyStroke(MOD_NONE, 0x2E)
            '[' -> KeyStroke(MOD_NONE, 0x2F)
            ']' -> KeyStroke(MOD_NONE, 0x30)
            '\\' -> KeyStroke(MOD_NONE, 0x31)
            ';' -> KeyStroke(MOD_NONE, 0x33)
            '\'' -> KeyStroke(MOD_NONE, 0x34)
            '`' -> KeyStroke(MOD_NONE, 0x35)
            ',' -> KeyStroke(MOD_NONE, 0x36)
            '.' -> KeyStroke(MOD_NONE, 0x37)
            '/' -> KeyStroke(MOD_NONE, 0x38)

            // 需要 Shift 的符号
            '!' -> KeyStroke(MOD_LSHIFT, 0x1E)
            '@' -> KeyStroke(MOD_LSHIFT, 0x1F)
            '#' -> KeyStroke(MOD_LSHIFT, 0x20)
            '$' -> KeyStroke(MOD_LSHIFT, 0x21)
            '%' -> KeyStroke(MOD_LSHIFT, 0x22)
            '^' -> KeyStroke(MOD_LSHIFT, 0x23)
            '&' -> KeyStroke(MOD_LSHIFT, 0x24)
            '*' -> KeyStroke(MOD_LSHIFT, 0x25)
            '(' -> KeyStroke(MOD_LSHIFT, 0x26)
            ')' -> KeyStroke(MOD_LSHIFT, 0x27)
            '_' -> KeyStroke(MOD_LSHIFT, 0x2D)
            '+' -> KeyStroke(MOD_LSHIFT, 0x2E)
            '{' -> KeyStroke(MOD_LSHIFT, 0x2F)
            '}' -> KeyStroke(MOD_LSHIFT, 0x30)
            '|' -> KeyStroke(MOD_LSHIFT, 0x31)
            ':' -> KeyStroke(MOD_LSHIFT, 0x33)
            '"' -> KeyStroke(MOD_LSHIFT, 0x34)
            '~' -> KeyStroke(MOD_LSHIFT, 0x35)
            '<' -> KeyStroke(MOD_LSHIFT, 0x36)
            '>' -> KeyStroke(MOD_LSHIFT, 0x37)
            '?' -> KeyStroke(MOD_LSHIFT, 0x38)

            else -> null
        }
    }
}
