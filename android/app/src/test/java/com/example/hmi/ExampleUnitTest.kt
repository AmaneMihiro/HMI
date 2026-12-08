package com.example.hmi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun modbusCrcMatchesKnownFrame() {
        val body = byteArrayOf(0x01, 0x03, 0x00, 0x00, 0x00, 0x0A)
        assertEquals(0xCDC5, Modbus.crc(body))
        val frame = Modbus.readRequest(1, 4, 1, 2)
        assertEquals(0, Modbus.crc(frame))
        assertEquals(8, frame.size)
    }

    @Test
    fun signedPositionAndFloatRoundTrip() {
        assertEquals(-1, Modbus.i32(0xFFFF, 0xFFFF))
        assertEquals(0x00011234, Modbus.i32(0x1234, 0x0001))
        val (lo, hi) = Modbus.floatToRegs(1.5f)
        assertEquals(1.5f, Modbus.floatFromRegs(lo, hi))
    }

    @Test
    fun analogScaleMatchesController() {
        assertEquals(4095, Modbus.daRaw(10f))
        assertTrue(kotlin.math.abs(Modbus.daVolts(Modbus.daRaw(6.37f)) - 6.37f) < 0.01f)
        assertEquals(5f, Modbus.adVolts(2048), 0.01f)
    }

    @Test
    fun discreteBitsAreLeastSignificantFirst() {
        val bits = Modbus.bits(byteArrayOf(1, 0xA5.toByte()), 8)
        assertEquals(listOf(1, 0, 1, 0, 0, 1, 0, 1), bits.toList())
    }

    @Test
    fun ginClosedIsActiveLow() {
        assertEquals(listOf(1, 0), closedBits(intArrayOf(0, 1)))
    }

    @Test
    fun exampleTaskIdsMatchUserRegisters() {
        assertEquals(2000, HD_TASK_CFG)
        assertEquals(2001, HD_TASK_MOVE)
        assertEquals(2000, IN_WORK)
        assertEquals("空闲", workLabel(0))
        assertEquals("轴配置", workLabel(1))
        assertEquals("点位运动", workLabel(2))
    }

    @Test
    fun alarmNamesFollowErrorBits() {
        assertEquals("X 急停 伺服报警", alarmText(listOf(AxisReading("X", error = (1 shl 4) or (1 shl 6)))))
        assertEquals("无报警", alarmText(defaultAxes()))
    }
}
