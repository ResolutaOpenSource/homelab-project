package com.rackpocket.app.svc.beszel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rackpocket.app.R
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.ui.kit.InfoRow
import com.rackpocket.app.ui.kit.Led
import com.rackpocket.app.ui.kit.LoadPane
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.SectionTitle
import com.rackpocket.app.ui.kit.StatTile
import com.rackpocket.app.ui.kit.StatusLight
import com.rackpocket.app.ui.kit.color
import com.rackpocket.app.ui.kit.formatBytes
import com.rackpocket.app.ui.kit.formatPercent
import com.rackpocket.app.ui.kit.rememberLoad
import java.util.Locale

/** Entry point: the list of systems, or one system's detail when a row was tapped. */
@Composable
fun BeszelScreen(profile: Profile, onBack: () -> Unit) {
    val api = remember(profile.id, profile.endpoint) { BeszelApi(profile) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var openName by rememberSaveable { mutableStateOf("") }

    val id = openId
    if (id == null) {
        SystemList(profile, api, onBack) { system ->
            openName = system.name
            openId = system.id
        }
    } else {
        BackHandler { openId = null }
        SystemDetail(api, id, openName, onBack = { openId = null })
    }
}

// ---------------------------------------------------------------------------------------------
// List
// ---------------------------------------------------------------------------------------------

@Composable
private fun SystemList(profile: Profile, api: BeszelApi, onBack: () -> Unit, onOpen: (BeszelSystem) -> Unit) {
    val load = rememberLoad(api) { api.systems() }

    RackScaffold(
        title = profile.displayName,
        subtitle = ServiceKind.BESZEL.title,
        onBack = onBack,
        actions = { RefreshAction(load.reload) },
    ) { padding ->
        LoadPane(load, Modifier.padding(padding)) { systems ->
            if (systems.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.beszel_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@LoadPane
            }
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "summary") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(
                            stringResource(R.string.beszel_tile_up),
                            systems.count { it.status == BeszelStatus.UP }.toString(),
                            Modifier.weight(1f),
                            accent = Led.ok,
                        )
                        val down = systems.count { it.status == BeszelStatus.DOWN }
                        StatTile(
                            stringResource(R.string.beszel_tile_down),
                            down.toString(),
                            Modifier.weight(1f),
                            accent = if (down > 0) Led.bad else MaterialTheme.colorScheme.onSurface,
                        )
                        StatTile(stringResource(R.string.beszel_tile_total), systems.size.toString(), Modifier.weight(1f))
                    }
                }
                item(key = "title") { SectionTitle(stringResource(R.string.beszel_systems)) }
                items(systems, key = { it.id }) { system -> SystemRow(system) { onOpen(system) } }
            }
        }
    }
}

@Composable
private fun SystemRow(system: BeszelSystem, onClick: () -> Unit) {
    Panel(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLight(system.status.light())
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    system.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (system.host.isNotBlank() && system.host != system.name) {
                    Text(
                        system.host,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                system.status.label(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Figures of a system that is not up are stale, so they are left out.
        if (system.status == BeszelStatus.UP && (system.cpu != null || system.memory != null || system.disk != null)) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                system.cpu?.let { MiniBar(stringResource(R.string.beszel_cpu), it, Modifier.weight(1f)) }
                system.memory?.let { MiniBar(stringResource(R.string.beszel_memory), it, Modifier.weight(1f)) }
                system.disk?.let { MiniBar(stringResource(R.string.beszel_disk), it, Modifier.weight(1f)) }
            }
        }
    }
}

/** Caption, value and a thin bar; three of these fit side by side in a list row. */
@Composable
private fun MiniBar(label: String, percent: Double, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row {
            Text(
                label,
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                String.format(Locale.getDefault(), "%.0f%%", percent),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        Bar(percent, 5)
    }
}

@Composable
private fun Bar(percent: Double, heightDp: Int) {
    val fraction = (percent / 100.0).coerceIn(0.0, 1.0).toFloat()
    Box(
        Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(RoundedCornerShape(50)).background(loadColor(percent)))
    }
}

// ---------------------------------------------------------------------------------------------
// Detail
// ---------------------------------------------------------------------------------------------

@Composable
private fun SystemDetail(api: BeszelApi, id: String, name: String, onBack: () -> Unit) {
    val load = rememberLoad(api, id) { api.detail(id) }
    val system = load.value?.system

    RackScaffold(
        title = system?.name ?: name,
        subtitle = system?.host?.takeIf { it.isNotBlank() && it != system.name },
        onBack = onBack,
        actions = { RefreshAction(load.reload) },
    ) { padding ->
        LoadPane(load, Modifier.padding(padding)) { detail ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { OverviewPanel(detail.system) }

                val sys = detail.system
                // "Now" figures only make sense while the system is reporting.
                val latest = detail.history.lastOrNull().takeIf { sys.status == BeszelStatus.UP }
                val cpu = latest?.cpu ?: sys.cpu
                val memory = latest?.memoryPercent ?: sys.memory
                val disk = latest?.diskPercent ?: sys.disk
                if (sys.status == BeszelStatus.UP && (cpu != null || memory != null || disk != null)) {
                    item { SectionTitle(stringResource(R.string.beszel_usage)) }
                    item {
                        Panel {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                cpu?.let { UsageLine(stringResource(R.string.beszel_cpu), it, null) }
                                memory?.let {
                                    UsageLine(stringResource(R.string.beszel_memory), it, usedOf(latest?.memoryUsed, latest?.memoryTotal))
                                }
                                disk?.let {
                                    UsageLine(stringResource(R.string.beszel_disk), it, usedOf(latest?.diskUsed, latest?.diskTotal))
                                }
                            }
                        }
                    }
                }

                if (latest != null && listOf(latest.netSent, latest.netReceived, latest.diskRead, latest.diskWrite).any { it != null }) {
                    item { SectionTitle(stringResource(R.string.beszel_activity)) }
                    item {
                        Panel {
                            latest.netReceived?.let { InfoRow(stringResource(R.string.beszel_net_received), rate(it)) }
                            latest.netSent?.let { InfoRow(stringResource(R.string.beszel_net_sent), rate(it)) }
                            latest.diskRead?.let { InfoRow(stringResource(R.string.beszel_disk_read), rate(it)) }
                            latest.diskWrite?.let { InfoRow(stringResource(R.string.beszel_disk_write), rate(it)) }
                        }
                    }
                }

                item { SectionTitle(stringResource(R.string.beszel_last_hour)) }
                item {
                    ChartPanel(stringResource(R.string.beszel_cpu), detail.history.mapNotNull { it.cpu })
                }
                item {
                    ChartPanel(stringResource(R.string.beszel_memory), detail.history.mapNotNull { it.memoryPercent })
                }

                val temps = latest?.temperatures.orEmpty()
                if (temps.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.beszel_temperatures)) }
                    item {
                        Panel {
                            temps.forEach { (sensor, value) ->
                                InfoRow(sensor, stringResource(R.string.beszel_celsius, String.format(Locale.getDefault(), "%.0f", value)))
                            }
                        }
                    }
                }

                if (detail.containers.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.beszel_containers, detail.containers.size)) }
                    item {
                        Panel {
                            detail.containers.forEach { ContainerLine(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewPanel(system: BeszelSystem) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLight(system.status.light())
            Spacer(Modifier.width(10.dp))
            Text(system.status.label(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        system.uptimeSeconds?.let { InfoRow(stringResource(R.string.beszel_uptime), uptime(it)) }
        system.agentVersion?.let { InfoRow(stringResource(R.string.beszel_agent_version), it) }
        system.hostname?.let { InfoRow(stringResource(R.string.beszel_hostname), it) }
        system.kernel?.let { InfoRow(stringResource(R.string.beszel_kernel), it) }
        system.cpuModel?.let { InfoRow(stringResource(R.string.beszel_cpu_model), it) }
        val cores = system.cores
        val threads = system.threads
        if (cores != null && threads != null) {
            InfoRow(stringResource(R.string.beszel_cores), stringResource(R.string.beszel_cores_threads, cores, threads))
        } else if (cores != null) {
            InfoRow(stringResource(R.string.beszel_cores), cores.toString())
        }
        if (system.loadAverage.isNotEmpty()) {
            InfoRow(
                stringResource(R.string.beszel_load_average),
                system.loadAverage.joinToString("  ") { String.format(Locale.getDefault(), "%.2f", it) },
            )
        }
    }
}

@Composable
private fun UsageLine(label: String, percent: Double, note: String?) {
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(8.dp))
            Text(
                note.orEmpty(),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatPercent(percent),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.height(6.dp))
        Bar(percent, 8)
    }
}

@Composable
private fun ContainerLine(container: BeszelContainer) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            container.name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            listOfNotNull(container.cpu?.let { formatPercent(it) }, container.memory?.let { formatBytes(it) }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** A 0–100 % line chart; [values] run from oldest to newest. */
@Composable
private fun ChartPanel(label: String, values: List<Double>) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (values.isNotEmpty()) {
                Text(
                    stringResource(
                        R.string.beszel_chart_range,
                        formatPercent(values.min()),
                        formatPercent(values.average()),
                        formatPercent(values.max()),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (values.size < 2) {
            Text(
                stringResource(R.string.beszel_no_history),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val line = ServiceKind.BESZEL.color
            val grid = MaterialTheme.colorScheme.outlineVariant
            Row(Modifier.fillMaxWidth().height(120.dp)) {
                Column(Modifier.fillMaxHeight().padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    AxisLabel("100%")
                    AxisLabel("50%")
                    AxisLabel("0%")
                }
                LineChart(values, line, grid, Modifier.weight(1f).fillMaxHeight().padding(vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun AxisLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LineChart(values: List<Double>, line: Color, grid: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        for (step in 0..2) {
            val y = h * step / 2f
            drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
        }
        val stepX = w / (values.size - 1)
        fun point(index: Int) = Offset(stepX * index, h - h * (values[index].coerceIn(0.0, 100.0) / 100.0).toFloat())

        val path = Path()
        val area = Path().apply { moveTo(0f, h) }
        values.indices.forEach { index ->
            val p = point(index)
            if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            area.lineTo(p.x, p.y)
        }
        area.lineTo(w, h)
        area.close()
        drawPath(area, line.copy(alpha = 0.15f))
        drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ---------------------------------------------------------------------------------------------
// Small helpers
// ---------------------------------------------------------------------------------------------

@Composable
private fun RefreshAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
    }
}

private fun BeszelStatus.light(): Color = when (this) {
    BeszelStatus.UP -> Led.ok
    BeszelStatus.DOWN -> Led.bad
    BeszelStatus.PENDING -> Led.warn
    BeszelStatus.PAUSED, BeszelStatus.UNKNOWN -> Led.idle
}

@Composable
private fun BeszelStatus.label(): String = stringResource(
    when (this) {
        BeszelStatus.UP -> R.string.beszel_status_up
        BeszelStatus.DOWN -> R.string.beszel_status_down
        BeszelStatus.PAUSED -> R.string.beszel_status_paused
        BeszelStatus.PENDING -> R.string.beszel_status_pending
        BeszelStatus.UNKNOWN -> R.string.beszel_status_unknown
    }
)

/** Service colour while things are calm, amber and red as a resource fills up. */
private fun loadColor(percent: Double): Color = when {
    percent >= 90 -> Led.bad
    percent >= 75 -> Led.warn
    else -> ServiceKind.BESZEL.color
}

@Composable
private fun usedOf(used: Long?, total: Long?): String? =
    if (used != null && total != null && total > 0) {
        stringResource(R.string.beszel_used_of, formatBytes(used), formatBytes(total))
    } else {
        null
    }

@Composable
private fun rate(bytesPerSecond: Long): String = stringResource(R.string.beszel_per_second, formatBytes(bytesPerSecond.coerceAtLeast(0)))

@Composable
private fun uptime(seconds: Long): String {
    val days = (seconds / 86_400).toInt()
    val hours = ((seconds % 86_400) / 3_600).toInt()
    val minutes = ((seconds % 3_600) / 60).toInt()
    return when {
        days > 0 -> stringResource(R.string.beszel_uptime_days, days, hours)
        hours > 0 -> stringResource(R.string.beszel_uptime_hours, hours, minutes)
        else -> stringResource(R.string.beszel_uptime_minutes, minutes)
    }
}
