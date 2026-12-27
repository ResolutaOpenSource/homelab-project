package com.rackpocket.app.svc.pihole

import android.os.SystemClock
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rackpocket.app.R
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.ui.kit.ConfirmDialog
import com.rackpocket.app.ui.kit.Led
import com.rackpocket.app.ui.kit.LoadPane
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.SectionTitle
import com.rackpocket.app.ui.kit.StatTile
import com.rackpocket.app.ui.kit.StatusLight
import com.rackpocket.app.ui.kit.color
import com.rackpocket.app.ui.kit.formatPercent
import com.rackpocket.app.ui.kit.rememberLoad
import com.rackpocket.app.ui.kit.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

/** 12345 -> "12,345" in the device's locale. */
internal fun formatCount(value: Long): String = NumberFormat.getIntegerInstance().format(value)

/** Like [formatCount], but shortens big numbers so they fit a tile: 1234567 -> "1.2M". */
private fun formatCompact(value: Long): String = when {
    value >= 10_000_000 -> String.format(Locale.getDefault(), "%.0fM", value / 1_000_000.0)
    value >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fM", value / 1_000_000.0)
    value >= 100_000 -> String.format(Locale.getDefault(), "%.0fK", value / 1_000.0)
    else -> formatCount(value)
}

@Composable
internal fun PiholeScreen(profile: Profile, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val handle = rememberLoad(profile.id) { PiholeApi.load(profile) }

    var working by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var confirmOff by remember { mutableStateOf(false) }

    // The controls stay locked from the tap until the fresh state has arrived.
    LaunchedEffect(handle.state) { working = false }

    fun switch(enabled: Boolean, seconds: Int? = null) {
        if (working) return
        working = true
        actionError = null
        scope.launch {
            try {
                PiholeApi.setBlocking(profile, enabled, seconds)
                handle.reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.userMessage(context)
                working = false
            }
        }
    }

    RackScaffold(
        title = profile.displayName,
        subtitle = profile.kind.title,
        onBack = onBack,
        actions = {
            IconButton(onClick = { actionError = null; handle.reload() }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
            }
        },
    ) { padding ->
        LoadPane(handle, Modifier.padding(padding)) { data ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BlockingPanel(
                    data = data,
                    working = working,
                    error = actionError,
                    onEnable = { switch(true) },
                    onDisable = { confirmOff = true },
                    onPause = { seconds -> switch(false, seconds) },
                    onTimerDone = { handle.reload() },
                )

                SectionTitle(stringResource(R.string.pihole_section_today))
                val s = data.summary
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(stringResource(R.string.pihole_stat_queries), formatCompact(s.queries), Modifier.weight(1f))
                    StatTile(
                        stringResource(R.string.pihole_stat_blocked),
                        formatCompact(s.blocked),
                        Modifier.weight(1f),
                        accent = profile.kind.color,
                    )
                    StatTile(stringResource(R.string.pihole_stat_percent), formatPercent(s.percentBlocked), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(stringResource(R.string.pihole_stat_gravity), formatCompact(s.gravityDomains), Modifier.weight(1f))
                    StatTile(stringResource(R.string.pihole_stat_clients), formatCompact(s.activeClients), Modifier.weight(1f))
                }

                data.topPermitted?.let { RankedPanel(stringResource(R.string.pihole_top_permitted), it, Led.ok) }
                data.topBlocked?.let { RankedPanel(stringResource(R.string.pihole_top_blocked), it, profile.kind.color) }
                data.topClients?.let {
                    RankedPanel(stringResource(R.string.pihole_top_clients), it, MaterialTheme.colorScheme.secondary)
                }
            }
        }
    }

    if (confirmOff) {
        ConfirmDialog(
            title = stringResource(R.string.pihole_off_title),
            text = stringResource(R.string.pihole_off_text),
            confirmLabel = stringResource(R.string.pihole_off_confirm),
            onConfirm = {
                confirmOff = false
                switch(false)
            },
            onDismiss = { confirmOff = false },
        )
    }
}

/** Status line with the on/off switch and, while blocking is on, the timed pauses. */
@Composable
private fun BlockingPanel(
    data: PiholeData,
    working: Boolean,
    error: String?,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onPause: (Int) -> Unit,
    onTimerDone: () -> Unit,
) {
    // Seconds left of a temporary pause; counts down locally and asks for fresh data at the end.
    val resumesAt = data.resumesAt
    var secondsLeft by remember(resumesAt) {
        mutableLongStateOf(if (resumesAt == null) 0 else secondsUntil(resumesAt))
    }
    LaunchedEffect(resumesAt) {
        if (resumesAt == null) return@LaunchedEffect
        while (true) {
            secondsLeft = secondsUntil(resumesAt)
            if (secondsLeft <= 0) break
            delay(1000)
        }
        delay(1200)
        onTimerDone()
    }

    val on = data.blocking == Blocking.ON
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLight(
                when (data.blocking) {
                    Blocking.ON -> Led.ok
                    Blocking.OFF -> Led.bad
                    Blocking.UNKNOWN -> Led.idle
                }
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(
                        when (data.blocking) {
                            Blocking.ON -> R.string.pihole_blocking_on
                            Blocking.OFF -> R.string.pihole_blocking_off
                            Blocking.UNKNOWN -> R.string.pihole_blocking_unknown
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val hint = when {
                    data.blocking == Blocking.ON -> stringResource(R.string.pihole_blocking_on_hint)
                    data.blocking == Blocking.OFF && resumesAt != null && secondsLeft > 0 ->
                        stringResource(R.string.pihole_resumes_in, formatCountdown(secondsLeft))
                    data.blocking == Blocking.OFF && resumesAt != null -> stringResource(R.string.pihole_resuming)
                    data.blocking == Blocking.OFF -> stringResource(R.string.pihole_blocking_off_hint)
                    else -> null
                }
                if (hint != null) {
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (working) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp).width(20.dp).height(20.dp), strokeWidth = 2.dp)
            }
            Switch(
                checked = on,
                onCheckedChange = { wanted -> if (wanted) onEnable() else onDisable() },
                enabled = !working,
            )
        }

        if (on) {
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.pihole_pause_for),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PauseButton(stringResource(R.string.pihole_pause_30s), !working) { onPause(30) }
                PauseButton(stringResource(R.string.pihole_pause_5m), !working) { onPause(300) }
                PauseButton(stringResource(R.string.pihole_pause_30m), !working) { onPause(1800) }
            }
        }

        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PauseButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Text(label, maxLines = 1)
    }
}

/** A titled list where each line carries a bar proportional to the biggest count. */
@Composable
private fun RankedPanel(title: String, items: List<Ranked>, barColor: Color) {
    SectionTitle(title)
    Panel {
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.pihole_top_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Panel
        }
        val max = items.maxOf { it.count }.coerceAtLeast(1)
        items.forEachIndexed { index, item ->
            if (index > 0) Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1}",
                    modifier = Modifier.width(24.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.weight(1f)) {
                    Text(item.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (item.detail != null) {
                        Text(
                            item.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    formatCount(item.count),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .padding(start = 24.dp)
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((item.count.toFloat() / max).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(barColor)
                )
            }
        }
    }
}

private fun secondsUntil(elapsedRealtimeMs: Long): Long =
    ((elapsedRealtimeMs - SystemClock.elapsedRealtime() + 999) / 1000).coerceAtLeast(0)

/** 272 -> "4:32". */
private fun formatCountdown(seconds: Long): String =
    String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)
