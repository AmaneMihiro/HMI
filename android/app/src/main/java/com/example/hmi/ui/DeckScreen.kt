package com.example.hmi.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hmi.AIO_NAMES
import com.example.hmi.HmiLink
import com.example.hmi.HmiState
import com.example.hmi.errorText
import com.example.hmi.workLabel
import com.example.hmi.ui.theme.DeckAlarm
import com.example.hmi.ui.theme.DeckBar
import com.example.hmi.ui.theme.DeckBarInk
import com.example.hmi.ui.theme.DeckBarMuted
import com.example.hmi.ui.theme.DeckBg
import com.example.hmi.ui.theme.DeckField
import com.example.hmi.ui.theme.DeckInk
import com.example.hmi.ui.theme.DeckLine
import com.example.hmi.ui.theme.DeckMuted
import com.example.hmi.ui.theme.DeckOn
import kotlin.math.abs

@Composable
fun DeckScreen(link: HmiLink) {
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

    Column(
        Modifier
            .fillMaxSize()
            .background(DeckBg),
    ) {
        Mast(state)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                0 -> AxisPage(state, link)
                1 -> PortPage(state, link)
                else -> LinkPage(state, link) {
                    permission.launch(
                        arrayOf(
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.BLUETOOTH_SCAN,
                        )
                    )
                }
            }
        }
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            Rail(page) { page = it }
        }
    }
}

@Composable
private fun Mast(state: HmiState) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(DeckBar)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SMC2xxE", color = DeckBarInk, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text(
                state.status,
                color = DeckBarInk,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
        val line = when {
            state.alarm != "无报警" -> state.alarm
            state.hint.isNotEmpty() -> state.hint
            else -> null
        }
        if (line != null) {
            Text(
                line,
                color = if (state.alarm != "无报警") Color(0xFFFFC1B5) else DeckBarMuted,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun AxisPage(state: HmiState, link: HmiLink) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        state.axes.forEach { axis ->
            AxisRow(axis.name, if (state.connected) axis.pos.toString() else "—", errorText(axis.error))
        }
        TaskRow(state, link)
        CommitRow(
            label = "倍率",
            value = state.feed,
            enabled = state.connected,
            range = 0f..100f,
            step = 5f,
            settle = 0.5f,
            format = { "${"%.0f".format(it)}%" },
            onCommit = { link.feed(it) },
        )
    }
}

@Composable
private fun PortPage(state: HmiState, link: HmiLink) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Section("模拟输入")
        Row {
            Readout("AD1", if (state.connected) "${"%.2f".format(state.ad.getOrElse(0) { 0f })} V" else "—", Modifier.weight(1f))
            Readout("AD2", if (state.connected) "${"%.2f".format(state.ad.getOrElse(1) { 0f })} V" else "—", Modifier.weight(1f))
        }
        Rule()
        Section("模拟输出")
        state.da.forEachIndexed { index, volts ->
            CommitRow(
                label = "DA${index + 1}",
                value = volts,
                enabled = state.connected,
                range = -10f..10f,
                step = 0.5f,
                settle = 0.05f,
                format = { "${"%.2f".format(it)} V" },
                onCommit = { link.analogOut(index, it) },
            )
        }
        Section("输入")
        BitGrid(state.gin, enabled = false) { _, _ -> }
        Section("输出")
        BitGrid(state.gout, enabled = state.connected) { index, on ->
            link.gout(index, !on)
        }
        Section("轴信号")
        state.axes.forEach { axis ->
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    axis.name,
                    color = DeckInk,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(28.dp),
                )
                axis.aio.forEachIndexed { index, on ->
                    val active = on != 0
                    Text(
                        AIO_NAMES.getOrElse(index) { "" },
                        color = if (active) DeckOn else DeckMuted,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkPage(state: HmiState, link: HmiLink, onScan: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            Text("从站", color = DeckInk, fontSize = 15.sp, modifier = Modifier.width(48.dp))
            StepKey("−") { link.setSlave(state.slaveId - 1) }
            Text(
                "${state.slaveId}",
                color = DeckInk,
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(40.dp),
            )
            StepKey("+") { link.setSlave(state.slaveId + 1) }
        }
        Rule()
        Text(
            if (state.scanning) "停止扫描" else "扫描设备",
            color = DeckInk,
            fontSize = 16.sp,
            modifier = Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .background(DeckField)
                .clickable { if (state.scanning) link.stopScan() else onScan() }
                .padding(vertical = 12.dp),
            textAlign = TextAlign.Center,
        )
        if (state.connected) {
            Text(
                "断开",
                color = DeckAlarm,
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .background(DeckField)
                    .clickable { link.disconnect() }
                    .padding(vertical = 12.dp),
            )
        }
        Rule()
        state.devices.forEach { device ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { link.connect(device) }
                    .padding(vertical = 10.dp),
            ) {
                Text(device.name, color = DeckInk, fontSize = 15.sp)
                Text(device.address, color = DeckMuted, fontSize = 12.sp)
            }
            Rule()
        }
    }
}

@Composable
private fun AxisRow(name: String, position: String, error: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, color = DeckInk, fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(32.dp))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(
                position,
                color = DeckInk,
                fontSize = 22.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
            )
            if (error.isNotEmpty()) {
                Text(error, color = DeckAlarm, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Rule()
}

@Composable
private fun TaskRow(state: HmiState, link: HmiLink) {
    Text(
        workLabel(state.workId),
        color = if (state.workId == 0) DeckMuted else DeckInk,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TaskKey("配置", state.connected, state.workId == 1, Modifier.weight(1f)) { link.startTask(true) }
        TaskKey("点位", state.connected, state.workId == 2, Modifier.weight(1f)) { link.startTask(false) }
        TaskKey("停止", state.connected && state.workId != 0, false, Modifier.weight(1f)) { link.stopTask() }
    }
    Rule()
}

@Composable
private fun TaskKey(
    label: String,
    enabled: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = when {
            !enabled -> DeckMuted
            active -> DeckOn
            else -> DeckInk
        },
        fontSize = 16.sp,
        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(DeckField)
            .clickable(enabled, onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun Readout(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 8.dp)) {
        Text(label, color = DeckMuted, fontSize = 14.sp)
        Text(
            value,
            color = DeckInk,
            fontSize = 20.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun CommitRow(
    label: String,
    value: Float,
    enabled: Boolean,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    settle: Float,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
) {
    var draft by remember { mutableStateOf<Float?>(null) }
    val shown = (draft ?: value).coerceIn(range.start, range.endInclusive)
    LaunchedEffect(value) {
        val held = draft
        if (held != null && abs(held - value) < settle) draft = null
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = DeckInk, fontSize = 16.sp, modifier = Modifier.width(52.dp))
        StepKey("−", enabled) {
            draft = ((draft ?: value) - step).coerceIn(range.start, range.endInclusive)
        }
        Text(
            format(shown),
            color = DeckInk,
            fontSize = 18.sp,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        StepKey("+", enabled) {
            draft = ((draft ?: value) + step).coerceIn(range.start, range.endInclusive)
        }
        Text(
            "下发",
            color = if (enabled) DeckInk else DeckMuted,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(start = 8.dp)
                .background(DeckField)
                .clickable(enabled) { onCommit(shown) }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
    Rule()
}

@Composable
private fun StepKey(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        color = if (enabled) DeckInk else DeckMuted,
        fontSize = 20.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .width(40.dp)
            .background(DeckField)
            .clickable(enabled, onClick = onClick)
            .padding(vertical = 6.dp),
    )
}

@Composable
private fun BitGrid(values: List<Int>, enabled: Boolean, onToggle: (Int, Boolean) -> Unit) {
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        values.chunked(8).forEachIndexed { row, items ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { column, raw ->
                    val index = row * 8 + column
                    val on = raw != 0
                    Text(
                        "${index + 1}",
                        color = if (on) DeckOn else DeckInk,
                        fontSize = 15.sp,
                        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .background(DeckField)
                            .clickable(enabled) { onToggle(index, on) }
                            .padding(vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        color = DeckInk,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Rail(page: Int, onPage: (Int) -> Unit) {
    Rule()
    Row(Modifier.fillMaxWidth()) {
        listOf("轴位", "端口", "链路").forEachIndexed { index, label ->
            val selected = page == index
            Column(
                Modifier
                    .weight(1f)
                    .clickable { onPage(index) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    label,
                    color = if (selected) DeckInk else DeckMuted,
                    fontSize = 16.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(if (selected) DeckInk else Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun Rule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(DeckLine))
}
