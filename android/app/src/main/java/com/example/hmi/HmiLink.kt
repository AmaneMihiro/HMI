package com.example.hmi

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Classic Bluetooth SPP carrying Modbus RTU.
 * The serial adapter on the controller must be 115200 8N1, as in example_Modbus.
 */
class HmiLink(private val context: Context) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
    private val modbus = ModbusLink()
    private val jobs = ArrayDeque<() -> Unit>()
    private val jobLock = Any()

    private var listener: ((HmiState) -> Unit)? = null
    private var state = HmiState()
    private var socket: BluetoothSocket? = null

    @Volatile
    private var pollRunning = false

    @Volatile
    var slaveId: Int = 1

    // example_all only notices a holding-register change, and a stop write does not
    // update the firmware shadow. Alternate two nonzero values so the task can start again.
    private val taskToken = intArrayOf(0, 0)

    private val found = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = intent.device() ?: return
                    addDevice(device)
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> edit { it.copy(scanning = false) }
            }
        }
    }

    fun setListener(callback: (HmiState) -> Unit) {
        listener = callback
        callback(state)
    }

    fun showStatus(text: String) {
        edit { it.copy(status = text, scanning = false) }
    }

    fun close() {
        disconnect()
        io.shutdownNow()
    }

    fun setSlave(id: Int) {
        slaveId = id.coerceIn(1, 247)
        edit { it.copy(slaveId = slaveId) }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        val radio = adapter
        if (radio == null || !radio.isEnabled) {
            edit { it.copy(status = "请先打开手机蓝牙", scanning = false) }
            return
        }
        stopScan()
        val devices = radio.bondedDevices.map { it.toBtDevice() }
        edit { it.copy(status = "正在扫描", scanning = true, devices = devices) }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(found, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(found, filter)
        }
        try {
            radio.startDiscovery()
        } catch (_: SecurityException) {
            stopScan()
            edit { it.copy(status = "没有蓝牙权限", scanning = false) }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        try {
            adapter?.cancelDiscovery()
        } catch (_: SecurityException) {
        }
        try {
            context.unregisterReceiver(found)
        } catch (_: IllegalArgumentException) {
        }
        if (state.scanning) edit { it.copy(scanning = false) }
    }

    fun connect(device: BtDevice) {
        stopScan()
        disconnect()
        edit { it.copy(status = "正在连接 ${device.name}", connected = false, hint = "") }
        io.execute {
            val radio = adapter
            if (radio == null) {
                edit { it.copy(status = "这台手机没有蓝牙") }
                return@execute
            }
            try {
                @SuppressLint("MissingPermission")
                radio.cancelDiscovery()
                val remote = radio.getRemoteDevice(device.address)
                val link = openSocket(remote)
                link.connect()
                socket = link
                modbus.attach(link.inputStream, link.outputStream)
                edit { it.copy(status = "已连接 ${device.name}", connected = true, hint = "") }
                pollLoop()
            } catch (_: IOException) {
                disconnect()
                edit { it.copy(status = "连接失败", connected = false) }
            } catch (_: SecurityException) {
                disconnect()
                edit { it.copy(status = "没有蓝牙权限", connected = false) }
            }
        }
    }

    fun disconnect() {
        val active = pollRunning || socket != null
        pollRunning = false
        synchronized(jobLock) { jobs.clear() }
        val link = socket
        socket = null
        modbus.attach(null, null)
        try {
            link?.close()
        } catch (_: IOException) {
        }
        if (active) {
            edit { it.copy(status = "未连接", connected = false) }
        }
    }

    fun gout(bit: Int, on: Boolean) {
        enqueue {
            modbus.writeCoil(slaveId, COIL_GOUT1 + bit, on)
            edit { current ->
                val bank = current.gout.toMutableList()
                if (bit in bank.indices) bank[bit] = if (on) 1 else 0
                current.copy(gout = bank, hint = "输出 ${bit + 1} ${if (on) "开" else "关"}")
            }
        }
    }

    fun analogOut(channel: Int, volts: Float) {
        enqueue {
            val raw = Modbus.daRaw(volts)
            modbus.writeRegisters(slaveId, HD_DA + channel, intArrayOf(raw))
            edit { current ->
                val next = current.da.toMutableList()
                if (channel in next.indices) next[channel] = volts.coerceIn(-10f, 10f)
                current.copy(da = next, hint = "DA${channel + 1} ${"%.2f".format(volts)} V")
            }
        }
    }

    fun feed(percent: Float) {
        enqueue {
            val ratio = (percent / 100f).coerceIn(0f, 0.999f)
            val (lo, hi) = Modbus.floatToRegs(ratio)
            modbus.writeRegisters(slaveId, HD_FEED, intArrayOf(lo, hi))
            edit { it.copy(feed = ratio * 100f, hint = "倍率 ${"%.0f".format(percent)}%") }
        }
    }

    fun startTask(configure: Boolean) {
        enqueue {
            val address = if (configure) HD_TASK_CFG else HD_TASK_MOVE
            val id = if (configure) 1 else 2
            val slot = if (configure) 0 else 1
            taskToken[slot] = if (taskToken[slot] == 1) 2 else 1
            modbus.writeRegisters(slaveId, address, intArrayOf(taskToken[slot]))
            val work = modbus.readRegisters(slaveId, 4, IN_WORK, 1)[0]
            edit {
                it.copy(
                    workId = work,
                    hint = if (work == id) "已进入${workLabel(work)}" else "控制器未切换任务",
                )
            }
        }
    }

    fun stopTask() {
        enqueue {
            val work = modbus.readRegisters(slaveId, 4, IN_WORK, 1)[0]
            val address = when (work) {
                1 -> HD_TASK_CFG
                2 -> HD_TASK_MOVE
                else -> null
            }
            if (address != null) modbus.writeRegisters(slaveId, address, intArrayOf(0))
            val now = modbus.readRegisters(slaveId, 4, IN_WORK, 1)[0]
            edit {
                it.copy(
                    workId = now,
                    hint = if (now == 0) "任务已停" else "任务收尾中",
                )
            }
        }
    }

    private fun enqueue(block: () -> Unit) {
        synchronized(jobLock) { jobs.add(block) }
    }

    private fun nextJob(): (() -> Unit)? {
        return synchronized(jobLock) {
            if (jobs.isEmpty()) null else jobs.removeFirst()
        }
    }

    private fun hasJob(): Boolean = synchronized(jobLock) { jobs.isNotEmpty() }

    private fun pollLoop() {
        pollRunning = true
        var fails = 0
        while (pollRunning) {
            val job = nextJob()
            try {
                if (job != null) job() else scanPass()
                fails = 0
            } catch (error: Exception) {
                if (!pollRunning) return
                fails += 1
                note(error.message ?: "通信失败")
                if (fails >= 6) {
                    note("通信中断")
                    disconnect()
                    return
                }
            }
            if (pollRunning && job == null) {
                try {
                    Thread.sleep(20)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun scanPass() {
        val slave = slaveId
        for (axis in 0 until AXIS_COUNT) {
            if (hasJob() || !pollRunning) return
            val words = modbus.readRegisters(slave, 4, IN_ENCP + axis * 2, 2)
            val position = Modbus.i32(words[0], words[1])
            edit { current ->
                val axes = defaultAxes(current.axes).toMutableList()
                axes[axis] = axes[axis].copy(pos = position)
                current.copy(axes = axes)
            }
        }
        var index = 0
        while (index < AXIS_COUNT) {
            if (hasJob() || !pollRunning) return
            val take = if (index + 1 < AXIS_COUNT) 2 else 1
            val words = modbus.readRegisters(slave, 4, IN_ERROR + index, take)
            val start = index
            edit { current ->
                val axes = defaultAxes(current.axes).toMutableList()
                words.forEachIndexed { offset, code ->
                    val at = start + offset
                    if (at < axes.size) axes[at] = axes[at].copy(error = code)
                }
                current.copy(axes = axes, alarm = alarmText(axes))
            }
            index += take
        }
        if (hasJob() || !pollRunning) return
        val ad = modbus.readRegisters(slave, 4, IN_AD, 2)
        edit { it.copy(ad = listOf(Modbus.adVolts(ad[0]), Modbus.adVolts(ad[1]))) }
        if (hasJob() || !pollRunning) return
        val feedWords = modbus.readRegisters(slave, 3, HD_FEED, 2)
        val feed = Modbus.floatFromRegs(feedWords[0], feedWords[1]) * 100f
        val da = modbus.readRegisters(slave, 3, HD_DA, 2)
        edit {
            it.copy(
                feed = if (feed.isFinite()) feed else 0f,
                da = listOf(Modbus.daVolts(da[0]), Modbus.daVolts(da[1])),
            )
        }
        if (hasJob() || !pollRunning) return
        val gin = closedBits(modbus.readBits(slave, 2, DI_GIN1, 16))
        val gout = modbus.readBits(slave, 1, COIL_GOUT1, 16).toList()
        edit { it.copy(gin = gin, gout = gout) }
        if (hasJob() || !pollRunning) return
        val aio = readAio(slave)
        edit { current ->
            val rows = unpackAio(aio, AXIS_COUNT)
            val axes = defaultAxes(current.axes).mapIndexed { i, axis -> axis.copy(aio = rows[i]) }
            current.copy(axes = axes, alarm = alarmText(axes))
        }
        if (hasJob() || !pollRunning) return
        val work = modbus.readRegisters(slave, 4, IN_WORK, 1)[0]
        edit { it.copy(workId = work) }
    }

    private fun readAio(slave: Int): IntArray {
        val total = AXIS_COUNT * 7
        val bits = IntArray(total)
        var filled = 0
        var address = DI_AIO
        while (filled < total) {
            val take = minOf(16, total - filled)
            val part = modbus.readBits(slave, 2, address, take)
            part.copyInto(bits, filled)
            filled += take
            address += take
        }
        return bits
    }

    private fun note(text: String) {
        edit { it.copy(hint = text) }
    }

    private fun edit(block: (HmiState) -> HmiState) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            state = block(state)
            listener?.invoke(state)
        } else {
            main.post { edit(block) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSocket(device: BluetoothDevice): BluetoothSocket {
        return try {
            device.createRfcommSocketToServiceRecord(sppUuid)
        } catch (_: IOException) {
            device.createInsecureRfcommSocketToServiceRecord(sppUuid)
        }
    }

    @SuppressLint("MissingPermission")
    private fun addDevice(device: BluetoothDevice) {
        val item = device.toBtDevice()
        edit { current ->
            if (current.devices.any { it.address == item.address }) current
            else current.copy(devices = current.devices + item)
        }
    }

    private fun Intent.device(): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= 33) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.toBtDevice(): BtDevice {
        val label = name?.takeIf { it.isNotBlank() } ?: "未命名设备"
        return BtDevice(label, address)
    }
}
