package com.ch9329.hidsender

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.ch9329.hidsender.databinding.ActivityMainBinding
import com.hoho.android.usbserial.driver.UsbSerialDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var usbSerialManager: UsbSerialManager
    private lateinit var senderEngine: HidSenderEngine

    private var pendingDriver: UsbSerialDriver? = null
    private var sendJob: Job? = null

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbSerialManager.ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val driver = pendingDriver
                    pendingDriver = null
                    if (granted && driver != null) {
                        openDriver(driver)
                    } else {
                        appendLog("❌ 用户拒绝了 USB 访问权限")
                    }
                }

                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    appendLog("检测到 USB 设备插入，尝试自动连接...")
                    tryConnectUsb()
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    appendLog("USB 设备已拔出")
                    usbSerialManager.close()
                    updateConnectionUi()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        usbSerialManager = UsbSerialManager(this)
        senderEngine = HidSenderEngine(usbSerialManager)

        setupUi()
        registerUsbReceiver()
        handleIncomingShareIntent(intent)
        tryConnectUsb()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onDestroy() {
        sendJob?.cancel()
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }
        usbSerialManager.close()
        super.onDestroy()
    }

    private fun setupUi() {
        // 延迟滑块：3ms ~ 30ms（progress 0..27 -> +3）
        binding.seekDelay.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvDelayLabel.text = "按键间隔：${progress + 3} ms"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.btnConnect.setOnClickListener {
            if (usbSerialManager.isConnected) {
                usbSerialManager.close()
                appendLog("已手动断开 USB 连接")
                updateConnectionUi()
            } else {
                tryConnectUsb()
            }
        }

        binding.rgBaudRate.setOnCheckedChangeListener { _, _ ->
            if (usbSerialManager.isConnected) {
                appendLog("波特率已切换，正在重新连接...")
                tryConnectUsb()
            }
        }

        binding.btnPaste.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if (text.isNotEmpty()) {
                binding.etContent.setText(text)
                appendLog("已从剪贴板读取 ${text.length} 个字符")
            } else {
                Toast.makeText(this, "剪贴板为空", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnClear.setOnClickListener {
            binding.etContent.setText("")
        }

        binding.btnSendCtrlD.setOnClickListener {
            if (!ensureConnected()) return@setOnClickListener
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    senderEngine.sendCtrlD()
                    withContext(Dispatchers.Main) {
                        appendLog("已手动发送 Ctrl+D")
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        appendLog("❌ 发送失败: ${e.message}")
                    }
                }
            }
        }

        binding.btnCopyKylinCmd.setOnClickListener {
            val cmd = "while true; do echo '>>> 等待发送端传输...'; base64 -d | xclip -selection clipboard && echo '✅ 已写入剪贴板'; done"
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Linux Receiver Cmd", cmd))
            Toast.makeText(this, "已复制通用Linux接收命令到手机剪贴板", Toast.LENGTH_SHORT).show()
            appendLog("通用Linux终端命令: $cmd")
        }

        binding.btnSend.setOnClickListener {
            startSending()
        }

        binding.btnStop.setOnClickListener {
            stopSending()
        }

        updateConnectionUi()
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter().apply {
            addAction(UsbSerialManager.ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            this,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    /**
     * 处理从 GOA输出源 或其他应用通过系统“分享”菜单传入的文本
     */
    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrEmpty()) {
                binding.etContent.setText(sharedText)
                appendLog("已接收外部分享文本（${sharedText.length} 字符）")
            }
        }
    }

    private fun getSelectedBaudRate(): Int {
        return if (binding.rbBaud115200.isChecked) 115200 else 9600
    }

    private fun getSelectedMode(): HidSenderEngine.SendMode {
        return when (binding.rgMode.checkedRadioButtonId) {
            R.id.rbModeBase64WithCmd -> HidSenderEngine.SendMode.BASE64_WITH_COMMAND
            R.id.rbModeDirectHid -> HidSenderEngine.SendMode.DIRECT_HID_UNICODE
            else -> HidSenderEngine.SendMode.BASE64_STREAM
        }
    }

    private fun tryConnectUsb() {
        val drivers = usbSerialManager.findAvailableDrivers()
        if (drivers.isEmpty()) {
            appendLog("未检测到 USB 串口设备（请插好 CH343 端并确认手机 OTG 已开）")
            updateConnectionUi()
            return
        }
        val driver = drivers.first()
        val device: UsbDevice = driver.device
        if (usbSerialManager.hasPermission(device)) {
            openDriver(driver)
        } else {
            pendingDriver = driver
            appendLog("正在请求 USB 访问权限...")
            usbSerialManager.requestPermission(device)
        }
    }

    private fun openDriver(driver: UsbSerialDriver) {
        val baud = getSelectedBaudRate()
        try {
            usbSerialManager.open(driver, baud)
            appendLog("✅ 已连接 ${usbSerialManager.connectedDeviceName} @ ${baud}bps")
            // 顺便查询一下 CH9329 芯片状态
            lifecycleScope.launch(Dispatchers.IO) {
                val info = senderEngine.queryChipInfo()
                withContext(Dispatchers.Main) {
                    if (info != null) {
                        val usbState = if (info.usbConnected) "已连接电脑" else "未接电脑"
                        val capsState = if (info.capsLockOn) "大写开" else "大写关"
                        appendLog("CH9329 握手成功 (v0x${info.version.toString(16)} | $usbState | $capsState)")
                    } else {
                        appendLog("串口已打开（未收到 CH9329 状态回包，请确认波特率是否匹配）")
                    }
                }
            }
        } catch (e: Exception) {
            appendLog("❌ 打开串口失败: ${e.message}")
        }
        updateConnectionUi()
    }

    private fun ensureConnected(): Boolean {
        if (!usbSerialManager.isConnected) {
            Toast.makeText(this, "请先连接 CH343 控制线", Toast.LENGTH_SHORT).show()
            tryConnectUsb()
            return false
        }
        return true
    }

    private fun startSending() {
        if (!ensureConnected()) return
        val content = binding.etContent.text?.toString().orEmpty()
        if (content.isEmpty()) {
            Toast.makeText(this, "请输入或粘贴要传输的内容", Toast.LENGTH_SHORT).show()
            return
        }

        val config = HidSenderEngine.SendConfig(
            mode = getSelectedMode(),
            keyDelayMs = (binding.seekDelay.progress + 3).toLong(),
            autoFixCapsLock = binding.cbAutoCapsLock.isChecked
        )

        setSendingUiState(true)
        // 传输期间保持屏幕常亮，防止长文本传输中途锁屏断连
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        sendJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                senderEngine.sendText(
                    rawText = content,
                    config = config,
                    onLog = { msg ->
                        launch(Dispatchers.Main) { appendLog(msg) }
                    },
                    onProgress = { p ->
                        val pct = if (p.total > 0) (p.current * 100 / p.total) else 0
                        launch(Dispatchers.Main) {
                            binding.progressBar.progress = pct
                            binding.tvProgress.text = "${p.message} ($pct%)"
                        }
                    }
                )
                withContext(Dispatchers.Main) {
                    binding.progressBar.progress = 100
                    binding.tvProgress.text = "✅ 传输完成"
                    Toast.makeText(this@MainActivity, "传输完成！", Toast.LENGTH_SHORT).show()
                }
            } catch (_: CancellationException) {
                // 紧急停止时补发一次全部抬起帧，防止目标电脑卡键
                try {
                    usbSerialManager.write(Ch9329Protocol.KEY_RELEASE_FRAME)
                } catch (_: Exception) {
                }
                withContext(Dispatchers.Main) {
                    binding.tvProgress.text = "已停止"
                    appendLog("⏹ 传输已手动中止（已发送按键释放帧）")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    binding.tvProgress.text = "传输出错"
                    appendLog("❌ 传输出错: ${e.message}")
                }
            } finally {
                withContext(Dispatchers.Main) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    setSendingUiState(false)
                }
            }
        }
    }

    private fun stopSending() {
        sendJob?.cancel()
        sendJob = null
    }

    private fun setSendingUiState(sending: Boolean) {
        binding.btnSend.isEnabled = !sending
        binding.btnStop.isEnabled = sending
        binding.etContent.isEnabled = !sending
        binding.btnConnect.isEnabled = !sending
    }

    private fun updateConnectionUi() {
        if (usbSerialManager.isConnected) {
            binding.tvConnectionStatus.text = "已连接：${usbSerialManager.connectedDeviceName}"
            binding.btnConnect.text = "断开"
        } else {
            binding.tvConnectionStatus.text = "未连接 USB 串口（请插 CH343 端并开 OTG）"
            binding.btnConnect.text = "连接"
        }
    }

    private fun appendLog(msg: String) {
        val ts = timeFormat.format(Date())
        binding.tvLog.append("[$ts] $msg\n")
        val layout = binding.tvLog.layout
        if (layout != null) {
            val scrollAmount = layout.getLineTop(binding.tvLog.lineCount) - binding.tvLog.height
            if (scrollAmount > 0) {
                binding.tvLog.scrollTo(0, scrollAmount)
            }
        }
    }
}
