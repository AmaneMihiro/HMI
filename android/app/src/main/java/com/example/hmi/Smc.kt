package com.example.hmi

data class BtDevice(val name: String, val address: String)

data class AxisReading(
    val name: String,
    val pos: Int = 0,
    val error: Int = 0,
    val aio: List<Int> = List(7) { 0 },
)

data class TracePoint(val x: Int, val y: Int)

data class HmiState(
    val status: String = "未连接",
    val connected: Boolean = false,
    val scanning: Boolean = false,
    val devices: List<BtDevice> = emptyList(),
    val slaveId: Int = 1,
    val axisCount: Int = 6,
    val axes: List<AxisReading> = defaultAxes(6),
    val gin: List<Int> = List(16) { 0 },
    val gin2: List<Int> = List(16) { 0 },
    val gout: List<Int> = List(16) { 0 },
    val gout2: List<Int> = List(16) { 0 },
    val ad: List<Float> = listOf(0f, 0f),
    val da: List<Float> = listOf(0f, 0f),
    val feed: Float = 0f,
    val alarm: String = "无报警",
    val log: List<String> = emptyList(),
    val trace: List<TracePoint> = emptyList(),
)

val AXIS_NAMES = listOf("X", "Y", "Z", "A", "C", "B", "U", "V", "W", "D", "E", "F", "G", "H", "I", "J")

val AIO_NAMES = listOf("正限位", "负限位", "原点", "报警", "到位", "准备", "探针")

private val ERROR_BITS = listOf(
    0 to "正极限",
    1 to "负极限",
    2 to "正软限",
    3 to "负软限",
    4 to "急停",
    5 to "连接监测",
    6 to "伺服报警",
    7 to "位置误差",
    8 to "龙门",
    11 to "看门狗",
    12 to "指令错误",
    13 to "速度超限",
    14 to "加速度超限",
    15 to "指令位置",
)

const val IN_ENCP = 1
const val IN_ERROR = 33
const val IN_AD = 49
const val HD_FEED = 1
const val HD_DA = 3
const val COIL_GOUT1 = 1
const val COIL_GOUT2 = 17
const val DI_GIN1 = 1
const val DI_GIN2 = 17
const val DI_AIO = 33

fun defaultAxes(count: Int, previous: List<AxisReading> = emptyList()): List<AxisReading> {
    val n = count.coerceIn(1, AXIS_NAMES.size)
    return List(n) { index ->
        previous.getOrNull(index)?.copy(name = AXIS_NAMES[index]) ?: AxisReading(AXIS_NAMES[index])
    }
}

fun errorText(code: Int): String {
    if (code == 0) return "无报警"
    val names = ERROR_BITS.filter { code and (1 shl it.first) != 0 }.map { it.second }
    return names.joinToString(" ").ifEmpty { "0x%04X".format(code) }
}

fun alarmText(axes: List<AxisReading>): String {
    val parts = axes.mapIndexedNotNull { index, axis ->
        if (axis.error == 0) null else "${axis.name} ${errorText(axis.error)}"
    }
    return parts.joinToString("；").ifEmpty { "无报警" }
}

fun closedBits(raw: IntArray): List<Int> = raw.map { if (it == 0) 1 else 0 }

fun unpackAio(bits: IntArray, axes: Int): List<List<Int>> {
    return List(axes) { axis ->
        List(7) { bit ->
            val index = axis * 7 + bit
            if (index < bits.size) bits[index] else 0
        }
    }
}
