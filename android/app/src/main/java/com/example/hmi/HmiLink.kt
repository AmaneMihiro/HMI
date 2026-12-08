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
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Classic Bluetooth SPP. The payload is Modbus RTU, the same map as example_Modbus.
 * A serial adapter between the phone and the controller must be 115200 8N1.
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

    @Volatile
    var axisCount: Int = 6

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

    fun setAxes(count: Int) {
        axisCount = count.coerceIn(1, AXIS_NAMES.size)
        edit { it.copy(axisCount = axisCount, axes = defaultAxes(axisCount, it.axes)) }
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
        edit { it.copy(status = "正在连接 ${device.name}", connected = false) }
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
                edit { it.copy(status = "已连接 ${device.name}", connected = true) }
                note("已连接 ${device.name}")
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

    fun gout(group: Int, bit: Int, on: Boolean) {
        enqueue {
            val address = (if (group == 1) COIL_GOUT1 else COIL_GOUT2) + bit
            modbus.writeCoil(slaveId, address, on)
            edit { current ->
                val bank = (if (group == 1) current.gout else current.gout2).toMutableList()
                if (bit in bank.indices) bank[bit] = if (on) 1 else 0
                if (group == 1) current.copy(gout = bank) else current.copy(gout2 = bank)
            }
            note("FC05 线圈 $address ← ${if (on) 1 else 0}")
        }
    }

    fun analogOut(channel: Int, volts: Float) {
        enqueue {
            val raw = Modbus.daRaw(volts)
            modbus.writeRegisters(slaveId, HD_DA + channel, intArrayOf(raw))
            edit { current ->
                val next = current.da.toMutableList()
                if (channel in next.indices) next[channel] = volts.coerceIn(-10f, 10f)
                current.copy(da = next)
            }
            note("FC16 保持 ${HD_DA + channel} ← DA${channel + 1} ${"%.2f".format(volts)}V")
        }
    }

    fun feed(percent: Float) {
        enqueue {
            val ratio = (percent / 100f).coerceIn(0f, 0.999f)
            val (lo, hi) = Modbus.floatToRegs(ratio)
            modbus.writeRegisters(slaveId, HD_FEED, intArrayOf(lo, hi))
            edit { it.copy(feed = ratio * 100f) }
            note("FC16 保持 1 ← 进给 ${"%.0f".format(percent)}%")
        }
    }

    fun clearTrace() {
        edit { it.copy(trace = emptyList()) }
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
        val count = axisCount
        val slave = slaveId
        for (axis in 0 until count) {
            if (hasJob() || !pollRunning) return
            val words = modbus.readRegisters(slave, 4, IN_ENCP + axis * 2, 2)
            val position = Modbus.i32(words[0], words[1])
            edit { current ->
                val axes = defaultAxes(count, current.axes).toMutableList()
                axes[axis] = axes[axis].copy(pos = position)
                current.copy(axes = axes, axisCount = count)
            }
        }
        var index = 0
        while (index < count) {
            if (hasJob() || !pollRunning) return
            val take = if (index + 1 < count) 2 else 1
            val words = modbus.readRegisters(slave, 4, IN_ERROR + index, take)
            val start = index
            edit { current ->
                val axes = defaultAxes(count, current.axes).toMutableList()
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
        val gin2 = closedBits(modbus.readBits(slave, 2, DI_GIN2, 16))
        val gout = modbus.readBits(slave, 1, COIL_GOUT1, 16).toList()
        val gout2 = modbus.readBits(slave, 1, COIL_GOUT2, 16).toList()
        edit { it.copy(gin = gin, gin2 = gin2, gout = gout, gout2 = gout2) }
        if (hasJob() || !pollRunning) return
        val aio = readAio(slave, count)
        edit { current ->
            val axes = defaultAxes(count, current.axes)
            val rows = unpackAio(aio, count)
            current.copy(axes = axes.mapIndexed { i, axis -> axis.copy(aio = rows[i]) })
        }
        edit { current ->
            val x = current.axes.getOrNull(0)?.pos ?: 0
            val y = current.axes.getOrNull(1)?.pos ?: 0
            val last = current.trace.lastOrNull()
            val trace = if (last == null || kotlin.math.abs(last.x - x) + kotlin.math.abs(last.y - y) >= 1) {
                (current.trace + TracePoint(x, y)).takeLast(300)
            } else {
                current.trace
            }
            current.copy(trace = trace, alarm = alarmText(current.axes))
        }
    }

    private fun readAio(slave: Int, count: Int): IntArray {
        val total = count * 7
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
        val line = "${stamp()}  $text"
        edit { it.copy(log = (it.log + line).takeLast(40)) }
    }

    private fun stamp(): String {
        val calendar = Calendar.getInstance()
        return "%02d:%02d:%02d".format(
            calendar.get(Calendar.HOUR_OF_DAY),
            calendar.get(Calendar.MINUTE),
            calendar.get(Calendar.SECOND),
        )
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
