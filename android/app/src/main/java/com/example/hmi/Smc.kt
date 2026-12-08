package com.example.hmi

data class BtDevice(val name: String, val address: String)

data class AxisReading(
    val name: String,
    val pos: Int = 0,
    val error: Int = 0,
    val aio: List<Int> = List(7) { 0 },
)

data class HmiState(
    val status: String = "未连接",
    val hint: String = "",
    val connected: Boolean = false,
    val scanning: Boolean = false,
    val devices: List<BtDevice> = emptyList(),
    val slaveId: Int = 1,
    val axes: List<AxisReading> = defaultAxes(),
    val gin: List<Int> = List(16) { 0 },
    val gout: List<Int> = List(16) { 0 },
    val ad: List<Float> = listOf(0f, 0f),
    val da: List<Float> = listOf(0f, 0f),
    val feed: Float = 0f,
    val alarm: String = "无报警",
    val workId: Int = 0,
)

const val AXIS_COUNT = 6

val AXIS_NAMES = listOf("X", "Y", "Z", "A", "C", "B")

val AIO_NAMES = listOf("正限", "负限", "原点", "报警", "到位", "就绪", "探针")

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

// Built-in Modbus map. User registers below come from example_all, which
// starts at S_*_USER_START (2000) and runs axis configuration plus the X-axis move.
const val IN_ENCP = 1
const val IN_ERROR = 33
const val IN_AD = 49
const val HD_FEED = 1
const val HD_DA = 3
const val COIL_GOUT1 = 1
const val DI_GIN1 = 1
const val DI_AIO = 33
const val HD_TASK_CFG = 2000
const val HD_TASK_MOVE = 2001
const val IN_WORK = 2000

fun workLabel(id: Int): String = when (id) {
    0 -> "空闲"
    1 -> "轴配置"
    2 -> "点位运动"
    else -> "任务 $id"
}

fun defaultAxes(previous: List<AxisReading> = emptyList()): List<AxisReading> {
    return List(AXIS_COUNT) { index ->
        previous.getOrNull(index)?.copy(name = AXIS_NAMES[index]) ?: AxisReading(AXIS_NAMES[index])
    }
}

fun errorText(code: Int): String {
    if (code == 0) return ""
    val names = ERROR_BITS.filter { code and (1 shl it.first) != 0 }.map { it.second }
    return names.joinToString(" ").ifEmpty { "0x%04X".format(code) }
}

fun alarmText(axes: List<AxisReading>): String {
    val parts = axes.mapNotNull { axis ->
        val text = errorText(axis.error)
        if (text.isEmpty()) null else "${axis.name} $text"
    }
    return parts.joinToString("  ").ifEmpty { "无报警" }
}

/** GIN is active when the contact is closed, which the controller reports as 0. */
fun closedBits(raw: IntArray): List<Int> = raw.map { if (it == 0) 1 else 0 }

fun unpackAio(bits: IntArray, axes: Int): List<List<Int>> {
    return List(axes) { axis ->
        List(7) { bit ->
            val index = axis * 7 + bit
            if (index < bits.size) bits[index] else 0
        }
    }
}
