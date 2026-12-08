package com.example.hmi

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt

class ModbusException(val code: Int) : Exception(
    when (code) {
        1 -> "功能码不支持"
        2 -> "寄存器地址非法"
        3 -> "数据值非法"
        4 -> "从站故障"
        6 -> "从站忙"
        else -> "从站异常 $code"
    }
)

class LinkException(message: String) : Exception(message)

object Modbus {
    fun crc(data: ByteArray, length: Int = data.size): Int {
        var crc = 0xFFFF
        for (index in 0 until length) {
            crc = crc xor (data[index].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    fun i32(lo: Int, hi: Int): Int {
        return (lo and 0xFFFF) or ((hi and 0xFFFF) shl 16)
    }

    fun floatFromRegs(lo: Int, hi: Int): Float {
        return Float.fromBits((lo and 0xFFFF) or ((hi and 0xFFFF) shl 16))
    }

    fun floatToRegs(value: Float): Pair<Int, Int> {
        val bits = value.toRawBits()
        return (bits and 0xFFFF) to ((bits ushr 16) and 0xFFFF)
    }

    fun adVolts(raw: Int): Float = (raw and 0xFFFF) * 10f / 4096f

    fun daVolts(raw: Int): Float {
        val signed = raw and 0xFFFF
        val value = if (signed and 0x8000 != 0) signed - 0x10000 else signed
        return value * 10f / 4096f
    }

    fun daRaw(volts: Float): Int {
        val clamped = volts.coerceIn(-10f, 10f)
        return (clamped / 10f * 4096f).roundToInt().coerceIn(-4096, 4095) and 0xFFFF
    }

    fun readRequest(slave: Int, function: Int, address: Int, count: Int): ByteArray {
        if (function == 3 || function == 4) {
            require(count in 1..2) { "保持和输入寄存器一次只能读 1 或 2 个" }
        }
        if (function == 1 || function == 2) {
            require(count in 1..31) { "线圈和离散输入一次最多读 31 点" }
        }
        return frame(
            slave,
            byteArrayOf(
                function.toByte(),
                (address shr 8).toByte(),
                address.toByte(),
                (count shr 8).toByte(),
                count.toByte(),
            ),
        )
    }

    fun writeRegisters(slave: Int, address: Int, values: IntArray): ByteArray {
        require(values.size in 1..2)
        val pdu = ByteArray(6 + values.size * 2)
        pdu[0] = 0x10
        pdu[1] = (address shr 8).toByte()
        pdu[2] = address.toByte()
        pdu[3] = 0
        pdu[4] = values.size.toByte()
        pdu[5] = (values.size * 2).toByte()
        values.forEachIndexed { index, value ->
            pdu[6 + index * 2] = (value shr 8).toByte()
            pdu[7 + index * 2] = value.toByte()
        }
        return frame(slave, pdu)
    }

    fun writeCoil(slave: Int, address: Int, on: Boolean): ByteArray {
        val flag = if (on) 0xFF00 else 0
        return frame(
            slave,
            byteArrayOf(
                5,
                (address shr 8).toByte(),
                address.toByte(),
                (flag shr 8).toByte(),
                flag.toByte(),
            ),
        )
    }

    fun parse(slave: Int, function: Int, raw: ByteArray): ByteArray {
        if (raw.size < 5) throw LinkException("应答太短")
        val checksum = (raw[raw.size - 2].toInt() and 0xFF) or ((raw[raw.size - 1].toInt() and 0xFF) shl 8)
        if (crc(raw, raw.size - 2) != checksum) throw LinkException("CRC 校验失败")
        if ((raw[0].toInt() and 0xFF) != (slave and 0xFF)) throw LinkException("从站地址不匹配")
        val actual = raw[1].toInt() and 0xFF
        if (actual == (function or 0x80)) {
            throw ModbusException(if (raw.size > 2) raw[2].toInt() and 0xFF else 0)
        }
        if (actual != function) throw LinkException("功能码不匹配")
        return raw.copyOfRange(2, raw.size - 2)
    }

    fun registers(payload: ByteArray, count: Int): IntArray {
        if (payload.isEmpty()) throw LinkException("应答没有数据")
        val bytes = payload[0].toInt() and 0xFF
        if (bytes != count * 2 || payload.size < 1 + bytes) throw LinkException("寄存器个数不符")
        return IntArray(count) { index ->
            ((payload[1 + index * 2].toInt() and 0xFF) shl 8) or (payload[2 + index * 2].toInt() and 0xFF)
        }
    }

    fun bits(payload: ByteArray, count: Int): IntArray {
        if (payload.isEmpty()) throw LinkException("应答没有数据")
        val data = payload.copyOfRange(1, payload.size)
        return IntArray(count) { index ->
            val byte = data.getOrNull(index / 8) ?: throw LinkException("位数据不够")
            (byte.toInt() ushr (index % 8)) and 1
        }
    }

    private fun frame(slave: Int, pdu: ByteArray): ByteArray {
        val body = ByteArray(1 + pdu.size)
        body[0] = slave.toByte()
        pdu.copyInto(body, 1)
        val checksum = crc(body)
        return body + byteArrayOf((checksum and 0xFF).toByte(), (checksum shr 8).toByte())
    }
}

/**
 * Modbus RTU on the Bluetooth SPP stream.
 * example_Modbus puts the controller in slave mode at 115200 8N1.
 * Holding and input registers are read one or two at a time.
 */
class ModbusLink {
    @Volatile
    private var output: OutputStream? = null
    private var reader: Thread? = null
    private val incoming = ArrayDeque<Byte>()
    private val incomingLock = Object()

    fun attach(input: InputStream?, output: OutputStream?) {
        reader?.interrupt()
        reader = null
        synchronized(incomingLock) { incoming.clear() }
        this.output = output
        if (input == null) return
        val thread = Thread({
            val buffer = ByteArray(256)
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    synchronized(incomingLock) {
                        for (index in 0 until count) incoming.add(buffer[index])
                        incomingLock.notifyAll()
                    }
                }
            } catch (_: IOException) {
                synchronized(incomingLock) { incomingLock.notifyAll() }
            }
        }, "modbus-rx")
        thread.isDaemon = true
        thread.start()
        reader = thread
    }

    fun readRegisters(slave: Int, function: Int, address: Int, count: Int): IntArray {
        val payload = exchange(slave, function, Modbus.readRequest(slave, function, address, count))
        return Modbus.registers(payload, count)
    }

    fun readBits(slave: Int, function: Int, address: Int, count: Int): IntArray {
        val payload = exchange(slave, function, Modbus.readRequest(slave, function, address, count))
        return Modbus.bits(payload, count)
    }

    fun writeRegisters(slave: Int, address: Int, values: IntArray) {
        exchange(slave, 0x10, Modbus.writeRegisters(slave, address, values))
    }

    fun writeCoil(slave: Int, address: Int, on: Boolean) {
        exchange(slave, 5, Modbus.writeCoil(slave, address, on))
    }

    private fun exchange(slave: Int, function: Int, request: ByteArray): ByteArray {
        val sink = output ?: throw LinkException("未连接")
        synchronized(this) {
            synchronized(incomingLock) { incoming.clear() }
            sink.write(request)
            sink.flush()
            return Modbus.parse(slave, function, readFrame())
        }
    }

    private fun readFrame(): ByteArray {
        val acc = ArrayList<Byte>(64)
        val deadline = System.currentTimeMillis() + 500
        var lastByte = 0L
        synchronized(incomingLock) {
            while (System.currentTimeMillis() < deadline) {
                if (incoming.isEmpty()) {
                    val now = System.currentTimeMillis()
                    if (acc.isNotEmpty() && now - lastByte > 40) return acc.toByteArray()
                    val slice = minOf(40L, deadline - now)
                    if (slice <= 0) break
                    incomingLock.wait(slice)
                    continue
                }
                while (incoming.isNotEmpty()) acc.add(incoming.removeFirst())
                lastByte = System.currentTimeMillis()
                if (frameReady(acc)) return acc.toByteArray()
            }
        }
        if (acc.isEmpty()) throw LinkException("应答超时")
        return acc.toByteArray()
    }

    private fun frameReady(acc: List<Byte>): Boolean {
        if (acc.size < 5) return false
        val function = acc[1].toInt() and 0xFF
        val total = when {
            function and 0x80 != 0 -> 5
            function == 1 || function == 2 || function == 3 || function == 4 -> {
                3 + (acc[2].toInt() and 0xFF) + 2
            }
            function == 5 || function == 6 || function == 15 || function == 16 -> 8
            else -> return false
        }
        return acc.size >= total
    }
}
