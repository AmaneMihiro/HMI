package com.example.hmi.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.hmi.AIO_NAMES
import com.example.hmi.HmiLink
import com.example.hmi.HmiState
import com.example.hmi.errorText
import com.example.hmi.ui.theme.HmiAlarm
import com.example.hmi.ui.theme.HmiBg
import com.example.hmi.ui.theme.HmiBlue
import com.example.hmi.ui.theme.HmiCard
import com.example.hmi.ui.theme.HmiGreen
import com.example.hmi.ui.theme.HmiHeader
import com.example.hmi.ui.theme.HmiInk
import com.example.hmi.ui.theme.HmiLine
import com.example.hmi.ui.theme.HmiMuted
import com.example.hmi.ui.theme.HmiOk
import com.example.hmi.ui.theme.HmiPath
import com.example.hmi.ui.theme.HmiTrack
import com.example.hmi.ui.theme.HmiWarn
import kotlinx.coroutines.delay
import java.util.Calendar

private val axisColors = mapOf(
    "X" to Color(0xFF2A6FDB),
    "Y" to Color(0xFF1F9D55),
    "Z" to Color(0xFFD7263D),
    "A" to Color(0xFFE09B12),
    "C" to Color(0xFF7A5AF8),
)

@Composable
fun SmcScreen(link: HmiLink) {
    var state by remember { mutableStateOf(HmiState()) }
    var page by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) link.startScan() else link.showStatus("需要蓝牙权限")
    }
    DisposableEffect(link) {
        link.setListener { state = it }
        onDispose { link.close() }
    }
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as Activity).window
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
        onDispose { controller.show(WindowInsetsCompat.Type.statusBars()) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(HmiBg)
            .windowInsetsPadding(
                WindowInsets.displayCutout
                    .only(WindowInsetsSides.Horizontal)
                    .union(WindowInsets(left = 24.dp, right = 24.dp)),
            ),
    ) {
        Header(state)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                0 -> RunPage(state, link)
                1 -> IoPage(state, link)
                2 -> PathPage(state, link)
                3 -> LogPage(state)
                else -> BluetoothPage(state, link) {
                    permission.launch(
                        arrayOf(
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.BLUETOOTH_SCAN,
                        )
                    )
                }
            }
        }
        Dock(page) { page = it }
    }
}

@Composable
private fun Header(state: HmiState) {
    var clock by remember { mutableStateOf(clockText()) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = clockText()
            delay(1000)
        }
    }
    val (banner, bannerColor, bannerInk) = when {
        !state.connected -> Triple(state.status, Color(0xFF8AA0B8), Color(0xFF102033))
        else -> Triple("系统运行正常", HmiOk, Color(0xFF06210F))
    }
    Row(
        Modifier.fillMaxWidth().background(HmiHeader).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("SMC2xxE", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        Text(
            banner,
            color = bannerInk,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 10.dp).widthIn(max = 160.dp).clip(RoundedCornerShape(6.dp)).background(bannerColor).padding(horizontal = 10.dp, vertical = 2.dp),
        )
        Text(
            state.alarm,
            color = if (state.alarm == "无报警") Color(0xFFD5DEEA) else Color(0xFFFFB4B4),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 10.dp).widthIn(max = 160.dp),
        )
        Text(
            state.log.lastOrNull() ?: "无日志",
            color = Color(0xFFD5DEEA),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        Text("${clock}  从站 ${state.slaveId}", color = Color(0xFFD5DEEA), fontSize = 12.sp)
    }
}

@Composable
private fun RunPage(state: HmiState, link: HmiLink) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Card(Modifier.weight(0.78f)) {
                SectionTitle("轴位置 脉冲")
                state.axes.forEachIndexed { index, axis ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(axisColors[axis.name] ?: Color(0xFF3D4D63)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(axis.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Text("${index + 1}", color = HmiMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp).width(24.dp))
                        Text(
                            if (axis.error == 0) "" else errorText(axis.error),
                            color = HmiAlarm,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        Text(
                            if (state.connected) "${axis.pos}" else "—",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            color = HmiInk,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            modifier = Modifier.width(88.dp),
                        )
                    }
                }
            }
            Card(Modifier.weight(1.22f)) {
                SectionTitle("状态")
                StatusLine("连接状态", state.status)
                StatusLine("从站地址", state.slaveId.toString())
                StatusLine("轴数", "%02d".format(state.axisCount))
                StatusLine("进给倍率", "${"%.0f".format(state.feed)}%")
                StatusLine(
                    "报警代码",
                    state.alarm,
                    if (state.alarm == "无报警") HmiOk else HmiAlarm,
                )
                FeedSlider(state, link)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Card(Modifier.weight(1f)) {
                SectionTitle("输入")
                LampGrid(state.gin.take(8), columns = 4)
            }
            Card(Modifier.weight(1f)) {
                SectionTitle("输出")
                OutputGrid(state.gout.take(8), 1, state.connected, link, columns = 4)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            SectionTitle("模拟量")
            state.ad.forEachIndexed { index, volts ->
                val percent = (volts / 10f * 100f).coerceIn(0f, 100f)
                Text(
                    "AD${index + 1}  ${"%.1f".format(percent)}%   ${"%.2f".format(volts)} V",
                    color = HmiInk,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Box(
                    Modifier.padding(top = 4.dp).fillMaxWidth().height(16.dp).clip(RoundedCornerShape(99.dp)).background(HmiTrack),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((volts / 10f).coerceIn(0f, 1f)).background(HmiGreen))
                }
            }
            state.da.forEachIndexed { index, volts ->
                DaSlider(index, volts, state.connected, link)
            }
        }
    }
}

@Composable
private fun IoPage(state: HmiState, link: HmiLink) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Card(Modifier.weight(1f)) {
                SectionTitle("gin1")
                LampGrid(state.gin, columns = 4)
            }
            Card(Modifier.weight(1f)) {
                SectionTitle("gin2")
                LampGrid(state.gin2, columns = 4)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Card(Modifier.weight(1f)) {
                SectionTitle("gout1")
                OutputGrid(state.gout, 1, state.connected, link, columns = 4)
            }
            Card(Modifier.weight(1f)) {
                SectionTitle("gout2")
                OutputGrid(state.gout2, 2, state.connected, link, columns = 4)
            }
        }
        Card {
            SectionTitle("轴IO")
            state.axes.forEach { axis ->
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(axis.name, fontWeight = FontWeight.Bold, color = HmiInk, fontSize = 13.sp, modifier = Modifier.width(28.dp))
                    AioRow(axis.aio)
                }
            }
        }
    }
}

@Composable
private fun PathPage(state: HmiState, link: HmiLink) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("轨迹")
            Spacer(Modifier.weight(1f))
            ActionButton("清除", Color(0xFFE8EEF5), true, HmiInk) { link.clearTrace() }
        }
        Canvas(
            Modifier.padding(top = 8.dp).fillMaxWidth().height(420.dp).clip(RoundedCornerShape(10.dp)).background(HmiPath),
        ) {
            val points = state.trace
            if (points.isEmpty()) return@Canvas
            val minX = points.minOf { it.x }.toFloat()
            val maxX = points.maxOf { it.x }.toFloat()
            val minY = points.minOf { it.y }.toFloat()
            val maxY = points.maxOf { it.y }.toFloat()
            val spanX = (maxX - minX).coerceAtLeast(1f)
            val spanY = (maxY - minY).coerceAtLeast(1f)
            val pad = 24.dp.toPx()
            fun px(x: Int) = pad + (x - minX) / spanX * (size.width - pad * 2)
            fun py(y: Int) = size.height - pad - (y - minY) / spanY * (size.height - pad * 2)
            val path = Path()
            points.forEachIndexed { index, point ->
                val x = px(point.x)
                val y = py(point.y)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, HmiWarn, style = Stroke(width = 3f))
            val last = points.last()
            drawCircle(HmiGreen, radius = 6f, center = Offset(px(last.x), py(last.y)))
        }
    }
}

@Composable
private fun LogPage(state: HmiState) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            SectionTitle("日志")
            if (state.log.isEmpty()) {
                Text("无日志", color = HmiMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            } else {
                state.log.asReversed().forEach { line ->
                    Text(
                        line,
                        color = HmiInk,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BluetoothPage(state: HmiState, link: HmiLink, onScan: () -> Unit) {
    Row(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Card(Modifier.weight(1.45f)) {
            SectionTitle("蓝牙  115200 8N1")
            OutlinedTextField(
                value = state.slaveId.toString(),
                onValueChange = { text -> text.toIntOrNull()?.let { link.setSlave(it) } },
                label = { Text("从站地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text("轴数", color = HmiMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            AxisCountPicker(state.axisCount) { link.setAxes(it) }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (state.scanning) "扫描中" else "扫描",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(HmiBlue).clickable(enabled = !state.scanning, onClick = onScan).padding(vertical = 10.dp),
                )
                Text(
                    "断开",
                    color = if (state.connected) HmiAlarm else HmiMuted,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).border(1.dp, if (state.connected) HmiAlarm else HmiLine, RoundedCornerShape(8.dp)).clickable(enabled = state.connected) { link.disconnect() }.padding(vertical = 10.dp),
                )
            }
        }
        Card(Modifier.weight(0.7f)) {
            SectionTitle("设备")
            state.devices.forEach { device ->
                Row(
                    Modifier.fillMaxWidth().clickable { link.connect(device) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        device.name,
                        fontWeight = FontWeight.Bold,
                        color = HmiInk,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        device.address,
                        color = HmiMuted,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Dock(page: Int, onPage: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().background(Color(0xFFF8FAFC)).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf("运行", "输入", "轨迹", "日志", "蓝牙").forEachIndexed { index, label ->
            val selected = page == index
            Text(
                label,
                color = if (selected) HmiBlue else Color(0xFF415066),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (selected) Color(0xFFE7EEFB) else Color.Transparent).clickable { onPage(index) }.padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun FeedSlider(state: HmiState, link: HmiLink) {
    var draft by remember { mutableStateOf<Float?>(null) }
    val shown = (draft ?: state.feed).coerceIn(0f, 100f)
    LaunchedEffect(state.feed) {
        val held = draft
        if (held != null && kotlin.math.abs(held - state.feed) < 0.5f) draft = null
    }
    Text("进给 ${"%.0f".format(shown)}%", color = HmiInk, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = shown,
            onValueChange = { draft = it },
            enabled = state.connected,
            valueRange = 0f..100f,
            modifier = Modifier.weight(1f).height(40.dp),
        )
        Text(
            "写入",
            color = if (state.connected) Color.White else HmiMuted,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(start = 8.dp)
                .width(52.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (state.connected) HmiBlue else HmiLine)
                .clickable(state.connected) { link.feed(shown) }
                .padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun DaSlider(channel: Int, volts: Float, enabled: Boolean, link: HmiLink) {
    var draft by remember(channel) { mutableStateOf<Float?>(null) }
    val pending = draft
    val shown = (pending ?: volts).coerceIn(-10f, 10f)
    LaunchedEffect(volts) {
        val held = draft
        if (held != null && kotlin.math.abs(held - volts) < 0.05f) draft = null
    }
    Text("DA${channel + 1}  ${"%.2f".format(shown)} V", color = HmiInk, fontSize = 13.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = shown,
            onValueChange = { draft = it },
            enabled = enabled,
            valueRange = -10f..10f,
            modifier = Modifier.weight(1f).height(40.dp),
        )
        Text(
            "写入",
            color = if (enabled) Color.White else HmiMuted,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(start = 8.dp)
                .width(52.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (enabled) HmiBlue else HmiLine)
                .clickable(enabled) { link.analogOut(channel, shown) }
                .padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun ColumnScope.LampGrid(values: List<Int>, columns: Int, fill: Boolean = false) {
    Column(
        verticalArrangement = if (fill) Arrangement.SpaceEvenly else Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp).then(if (fill) Modifier.weight(1f) else Modifier),
    ) {
        values.chunked(columns).forEachIndexed { row, items ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { column, closed ->
                    val index = row * columns + column
                    val on = closed != 0
                    Column(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF4F7FB))
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) HmiGreen else Color(0xFFC5CED8)))
                            Text(" ${index + 1}", color = HmiMuted, fontSize = 13.sp)
                        }
                        Text(if (on) "闭合" else "断开", color = HmiInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                repeat(columns - items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ColumnScope.OutputGrid(values: List<Int>, group: Int, enabled: Boolean, link: HmiLink, columns: Int, fill: Boolean = false) {
    Column(
        verticalArrangement = if (fill) Arrangement.SpaceEvenly else Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp).then(if (fill) Modifier.weight(1f) else Modifier),
    ) {
        values.chunked(columns).forEachIndexed { row, items ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { column, on ->
                    val index = row * columns + column
                    val active = on != 0
                    Column(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) HmiGreen else Color(0xFFE8EEF5))
                            .clickable(enabled) { link.gout(group, index, !active) }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("${index + 1}", color = if (active) Color.White.copy(alpha = 0.85f) else HmiMuted, fontSize = 13.sp)
                        Text(
                            if (active) "开启" else "关闭",
                            color = if (active) Color.White else HmiInk,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
                repeat(columns - items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun AxisCountPicker(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf(4, 6, 8, 10, 12, 14, 16).forEach { count ->
            val on = selected == count
            Box(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, if (on) HmiBlue else HmiLine, RoundedCornerShape(6.dp))
                    .background(if (on) HmiBlue else Color.Transparent)
                    .clickable { onSelect(count) },
                contentAlignment = Alignment.Center,
            ) {
                Text("%02d".format(count), color = if (on) Color.White else HmiInk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun RowScope.AioRow(bits: List<Int>) {
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        bits.forEachIndexed { index, on ->
            val active = on != 0
            Text(
                AIO_NAMES.getOrElse(index) { "$index" },
                color = if (active) Color(0xFF0E6B32) else HmiMuted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(if (active) Color(0xFFE7F8EE) else Color(0xFFF4F7FB)).padding(vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, valueColor: Color = HmiInk) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = HmiMuted, fontSize = 13.sp, modifier = Modifier.width(76.dp))
        Text(value, color = valueColor, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.Bold, color = HmiInk, fontSize = 14.sp)
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(HmiCard).padding(10.dp)) {
        content()
    }
}

@Composable
private fun ActionButton(
    label: String,
    color: Color,
    enabled: Boolean,
    content: Color = Color.White,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = if (enabled) content else HmiMuted,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (enabled) color else HmiLine).clickable(enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

private fun clockText(): String {
    val calendar = Calendar.getInstance()
    return "%02d:%02d:%02d".format(
        calendar.get(Calendar.HOUR_OF_DAY),
        calendar.get(Calendar.MINUTE),
        calendar.get(Calendar.SECOND),
    )
}
