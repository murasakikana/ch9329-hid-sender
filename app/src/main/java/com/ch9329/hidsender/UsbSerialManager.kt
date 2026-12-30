package com.ch9329.hidsender

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.ProbeTable
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.io.IOException

/**
 * USB 串口连接管理器，重点兼容 CH343 (USB CDC-ACM) 及常见 CH340/CP210x/FTDI
 */
class UsbSerialManager(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.ch9329.hidsender.USB_PERMISSION"
        private const val WRITE_TIMEOUT_MS = 1000
    }

    private val usbManager: UsbManager =
        context.getSystemService(Context.USB_SERVICE) as UsbManager

    private var connection: UsbDeviceConnection? = null
    private var serialPort: UsbSerialPort? = null
    var connectedDeviceName: String? = null
        private set

    val isConnected: Boolean
        get() = serialPort != null

    /**
     * 扫描可用的 USB 串口驱动（优先使用默认探测器，未命中时使用自定义 CH343/CH34x 表兜底）
     */
    fun findAvailableDrivers(): List<UsbSerialDriver> {
        val defaultDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        if (defaultDrivers.isNotEmpty()) {
            return defaultDrivers
        }
        val customTable = ProbeTable().apply {
            // CH343 采用标准 USB CDC-ACM 协议
            addProduct(0x1A86, 0x55D3, CdcAcmSerialDriver::class.java)
            // CH9102 / CH340
            addProduct(0x1A86, 0x55D4, CdcAcmSerialDriver::class.java)
            addProduct(0x1A86, 0x7523, Ch34xSerialDriver::class.java)
        }
        return UsbSerialProber(customTable).findAllDrivers(usbManager)
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    fun requestPermission(device: UsbDevice) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
        val pendingIntent = PendingIntent.getBroadcast(context, 0, intent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }

    /**
     * 打开串口
     */
    @Throws(IOException::class)
    fun open(driver: UsbSerialDriver, baudRate: Int) {
        close()
        val device = driver.device
        val conn = usbManager.openDevice(device)
            ?: throw IOException("无法打开 USB 设备，请检查 OTG 开关与 USB 授权")

        val port = driver.ports.firstOrNull()
            ?: throw IOException("未找到可用串口端口")

        try {
            port.open(conn)
            port.setParameters(
                baudRate,
                UsbSerialPort.DATABITS_8,
                UsbSerialPort.STOPBITS_1,
                UsbSerialPort.PARITY_NONE
            )
            port.dtr = true
            port.rts = true

            this.connection = conn
            this.serialPort = port
            this.connectedDeviceName = buildDeviceLabel(device)
        } catch (e: Exception) {
            try {
                port.close()
            } catch (_: Exception) {
            }
            conn.close()
            throw IOException("串口初始化失败: ${e.message}", e)
        }
    }

    @Throws(IOException::class)
    fun write(data: ByteArray) {
        val port = serialPort ?: throw IOException("串口未连接")
        port.write(data, WRITE_TIMEOUT_MS)
    }

    /**
     * 读取芯片响应数据（用于查询 CH9329 LED/连接状态）
     */
    fun read(buffer: ByteArray, timeoutMs: Int = 200): Int {
        val port = serialPort ?: return 0
        return try {
            port.read(buffer, timeoutMs)
        } catch (_: Exception) {
            0
        }
    }

    /**
     * 清空接收缓冲区中残留字节
     */
    fun drainInput() {
        val tmp = ByteArray(64)
        read(tmp, 30)
    }

    fun close() {
        try {
            serialPort?.close()
        } catch (_: Exception) {
        }
        try {
            connection?.close()
        } catch (_: Exception) {
        }
        serialPort = null
        connection = null
        connectedDeviceName = null
    }

    private fun buildDeviceLabel(device: UsbDevice): String {
        val vid = String.format("%04X", device.vendorId)
        val pid = String.format("%04X", device.productId)
        val chipHint = when {
            device.vendorId == 0x1A86 && device.productId == 0x55D3 -> "CH343"
            device.vendorId == 0x1A86 && device.productId == 0x7523 -> "CH340"
            device.vendorId == 0x1A86 && device.productId == 0x55D4 -> "CH9102"
            else -> device.productName ?: "USB Serial"
        }
        return "$chipHint ($vid:$pid)"
    }
}
