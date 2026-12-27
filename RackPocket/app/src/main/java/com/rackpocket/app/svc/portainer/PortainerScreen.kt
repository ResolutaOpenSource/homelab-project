package com.rackpocket.app.svc.portainer

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rackpocket.app.R
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.net.ApiException
import com.rackpocket.app.core.net.Net
import com.rackpocket.app.ui.kit.ConfirmDialog
import com.rackpocket.app.ui.kit.InfoRow
import com.rackpocket.app.ui.kit.Led
import com.rackpocket.app.ui.kit.LoadPane
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.SectionTitle
import com.rackpocket.app.ui.kit.StatTile
import com.rackpocket.app.ui.kit.StatusLight
import com.rackpocket.app.ui.kit.rememberLoad
import com.rackpocket.app.ui.kit.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.DateFormat
import java.util.Date

private const val LOG_TAIL = 200

/**
 * Root of the Portainer screens. Navigation is plain state: which environment, which container
 * and whether its logs are open. With a single environment the list is skipped.
 */
@Composable
fun PortainerScreen(profile: Profile, onBack: () -> Unit) {
    val api = remember(profile.id, profile.endpoint, profile.credentials) { PortainerApi(profile) }
    val environments = rememberLoad(api) { api.environments() }

    var environmentId by rememberSaveable { mutableStateOf<Int?>(null) }
    var containerId by rememberSaveable { mutableStateOf<String?>(null) }
    var containerName by rememberSaveable { mutableStateOf("") }
    var logsOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var stacksTab by rememberSaveable { mutableStateOf(false) }

    val list = environments.value
    val onlyOne = list?.size == 1
    val environment = if (onlyOne) list?.first() else list?.firstOrNull { it.id == environmentId }
    val openContainer = containerId

    when {
        environment == null -> EnvironmentList(
            title = profile.displayName,
            onBack = onBack,
            onReload = environments.reload,
            onOpen = {
                query = ""
                stacksTab = false
                environmentId = it.id
            },
        ) { content -> LoadPane(environments) { content(it) } }

        openContainer == null -> EnvironmentScreen(
            api = api,
            environment = environment,
            subtitle = profile.displayName,
            query = query,
            onQuery = { query = it },
            stacksTab = stacksTab,
            onTab = { stacksTab = it },
            onOpen = {
                containerName = it.name
                containerId = it.id
            },
            onBack = { if (onlyOne) onBack() else environmentId = null },
        )

        !logsOpen -> ContainerScreen(
            api = api,
            environmentId = environment.id,
            containerId = openContainer,
            name = containerName,
            subtitle = environment.name,
            onLogs = { logsOpen = true },
            onBack = { containerId = null },
        )

        else -> LogsScreen(
            api = api,
            environmentId = environment.id,
            containerId = openContainer,
            name = containerName,
            onBack = { logsOpen = false },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Environments
// ---------------------------------------------------------------------------------------------

@Composable
private fun EnvironmentList(
    title: String,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onOpen: (PortainerEnvironment) -> Unit,
    loader: @Composable (@Composable (List<PortainerEnvironment>) -> Unit) -> Unit,
) {
    RackScaffold(
        title = title,
        subtitle = stringResource(R.string.portainer_environments),
        onBack = onBack,
        actions = { RefreshButton(onReload) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            loader { list ->
                if (list.isEmpty()) {
                    EmptyNote(stringResource(R.string.portainer_no_environments))
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(list, key = { it.id }) { env ->
                            val snapshot = env.snapshot
                            ListRow(
                                light = if (env.isUp) Led.ok else Led.bad,
                                title = env.name,
                                mono = env.url.takeIf { it.isNotBlank() },
                                text = when {
                                    !env.isUp -> stringResource(R.string.portainer_env_down)
                                    snapshot == null -> stringResource(R.string.portainer_env_no_snapshot)
                                    else -> stringResource(R.string.portainer_env_summary, snapshot.running, snapshot.stopped)
                                },
                                onClick = { onOpen(env) },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// One environment: counts, containers, stacks
// ---------------------------------------------------------------------------------------------

private class EnvironmentData(val containers: List<PortainerContainer>, val images: Int?, val volumes: Int?)

@Composable
private fun EnvironmentScreen(
    api: PortainerApi,
    environment: PortainerEnvironment,
    subtitle: String,
    query: String,
    onQuery: (String) -> Unit,
    stacksTab: Boolean,
    onTab: (Boolean) -> Unit,
    onOpen: (PortainerContainer) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val id = environment.id
    val data = rememberLoad(api, id) {
        coroutineScope {
            // The two counts are extras: when they fail the container list still shows.
            val images = async { optional { api.imageCount(id) } }
            val volumes = async { optional { api.volumeCount(id) } }
            EnvironmentData(api.containers(id), images.await(), volumes.await())
        }
    }
    val stacks = rememberLoad(api, id) { api.stacks().filter { it.environmentId == id }.sortedBy { it.name.lowercase() } }

    RackScaffold(
        title = environment.name.ifBlank { subtitle },
        subtitle = subtitle,
        onBack = onBack,
        actions = { RefreshButton { data.reload(); stacks.reload() } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!environment.isDocker) {
                EmptyNote(stringResource(R.string.portainer_unsupported))
                return@Column
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !stacksTab,
                    onClick = { onTab(false) },
                    label = { Text(stringResource(R.string.portainer_containers)) },
                )
                FilterChip(
                    selected = stacksTab,
                    onClick = { onTab(true) },
                    label = { Text(stringResource(R.string.portainer_stacks)) },
                )
            }
            if (stacksTab) {
                LoadPane(stacks) { StackList(it) }
            } else {
                LoadPane(data) { ContainerList(it, environment.snapshot, query, onQuery, onOpen) }
            }
        }
    }
}

@Composable
private fun ContainerList(
    data: EnvironmentData,
    snapshot: PortainerSnapshot?,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (PortainerContainer) -> Unit,
) {
    val needle = query.trim()
    val shown = remember(data, needle) {
        data.containers
            .filter { needle.isEmpty() || it.name.contains(needle, true) || it.image.contains(needle, true) }
            .sortedWith(compareBy({ !it.isActive }, { it.name.lowercase() }))
    }
    val running = data.containers.count { it.isRunning }
    val total = data.containers.size
    val images = data.images ?: snapshot?.images
    val volumes = data.volumes ?: snapshot?.volumes

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "counts") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(stringResource(R.string.portainer_running), running.toString(), Modifier.weight(1f), accent = Led.ok)
                    StatTile(stringResource(R.string.portainer_stopped), (total - running).toString(), Modifier.weight(1f))
                    StatTile(stringResource(R.string.portainer_total), total.toString(), Modifier.weight(1f))
                }
                if (images != null || volumes != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(stringResource(R.string.portainer_images), images?.toString() ?: "—", Modifier.weight(1f))
                        StatTile(stringResource(R.string.portainer_volumes), volumes?.toString() ?: "—", Modifier.weight(1f))
                    }
                }
            }
        }
        item(key = "search") {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.portainer_search)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.portainer_clear_search))
                        }
                    }
                },
            )
        }
        if (shown.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(if (total == 0) R.string.portainer_no_containers else R.string.portainer_no_matches),
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(shown, key = { it.id }) { container ->
            ListRow(
                light = container.light(),
                title = container.name,
                mono = container.image,
                text = container.status.ifBlank { stateLabel(container.state) },
                onClick = { onOpen(container) },
            )
        }
    }
}

@Composable
private fun StackList(stacks: List<PortainerStack>) {
    if (stacks.isEmpty()) {
        EmptyNote(stringResource(R.string.portainer_no_stacks))
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(stacks, key = { it.id }) { stack ->
            val active = stack.status != 2
            val status = stringResource(if (active) R.string.portainer_stack_active else R.string.portainer_stack_inactive)
            val type = when (stack.type) {
                1 -> stringResource(R.string.portainer_stack_swarm)
                2 -> stringResource(R.string.portainer_stack_compose)
                3 -> stringResource(R.string.portainer_stack_kubernetes)
                else -> null
            }
            ListRow(
                light = if (active) Led.ok else Led.idle,
                title = stack.name,
                mono = null,
                text = if (type == null) status else stringResource(R.string.portainer_stack_line, type, status),
                onClick = null,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// One container
// ---------------------------------------------------------------------------------------------

@Composable
private fun ContainerScreen(
    api: PortainerApi,
    environmentId: Int,
    containerId: String,
    name: String,
    subtitle: String,
    onLogs: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gone = stringResource(R.string.portainer_container_gone)
    val load = rememberLoad(api, environmentId, containerId) {
        api.container(environmentId, containerId) ?: throw IllegalStateException(gone)
    }
    var running by remember { mutableStateOf<ContainerAction?>(null) }
    var asking by remember { mutableStateOf<ContainerAction?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    fun perform(action: ContainerAction) {
        if (running != null) return
        running = action
        failure = null
        scope.launch {
            try {
                api.act(environmentId, containerId, action)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = context.getString(R.string.portainer_action_failed, e.serverMessage(context))
            }
            running = null
            load.reload()
        }
    }

    RackScaffold(
        title = name,
        subtitle = subtitle,
        onBack = onBack,
        actions = { RefreshButton(load.reload) },
    ) { padding ->
        LoadPane(load, Modifier.padding(padding)) { container ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusLight(container.light())
                        Spacer(Modifier.width(10.dp))
                        Text(stateLabel(container.state), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    if (container.status.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            container.status,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                SectionTitle(stringResource(R.string.portainer_actions))
                val busy = running != null
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (container.isActive) {
                        ActionButton(R.string.portainer_stop, ContainerAction.STOP, running, Modifier.weight(1f)) { asking = it }
                        ActionButton(R.string.portainer_restart, ContainerAction.RESTART, running, Modifier.weight(1f)) { asking = it }
                    } else {
                        ActionButton(R.string.portainer_start, ContainerAction.START, running, Modifier.weight(1f), primary = true) { perform(it) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (container.isRunning) {
                        ActionButton(R.string.portainer_pause, ContainerAction.PAUSE, running, Modifier.weight(1f)) { perform(it) }
                    } else if (container.isPaused) {
                        ActionButton(R.string.portainer_resume, ContainerAction.RESUME, running, Modifier.weight(1f), primary = true) { perform(it) }
                    }
                    OutlinedButton(onClick = onLogs, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.portainer_logs))
                    }
                }
                failure?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }

                SectionTitle(stringResource(R.string.portainer_details))
                Panel {
                    InfoRow(stringResource(R.string.portainer_image), container.image)
                    if (container.created > 0) {
                        InfoRow(stringResource(R.string.portainer_created), formatWhen(container.created))
                    }
                    InfoRow(stringResource(R.string.portainer_container_id), container.id.take(12))
                    if (container.command.isNotBlank()) {
                        InfoRow(stringResource(R.string.portainer_command), container.command)
                    }
                }

                SectionTitle(stringResource(R.string.portainer_ports))
                Panel {
                    val ports = portLines(container.ports)
                    if (ports.isEmpty()) {
                        Text(
                            stringResource(R.string.portainer_no_ports),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ports.forEach { (text, published) ->
                        Text(
                            if (published) text else stringResource(R.string.portainer_port_not_published, text),
                            modifier = Modifier.padding(vertical = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            color = if (published) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    when (val action = asking) {
        ContainerAction.STOP -> ConfirmDialog(
            title = stringResource(R.string.portainer_stop_title, name),
            text = stringResource(R.string.portainer_stop_text),
            confirmLabel = stringResource(R.string.portainer_stop),
            onConfirm = { asking = null; perform(action) },
            onDismiss = { asking = null },
        )
        ContainerAction.RESTART -> ConfirmDialog(
            title = stringResource(R.string.portainer_restart_title, name),
            text = stringResource(R.string.portainer_restart_text),
            confirmLabel = stringResource(R.string.portainer_restart),
            onConfirm = { asking = null; perform(action) },
            onDismiss = { asking = null },
        )
        else -> Unit
    }
}

/** A button for one action; shows a spinner while that action runs and is disabled while any runs. */
@Composable
private fun ActionButton(
    label: Int,
    action: ContainerAction,
    running: ContainerAction?,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: (ContainerAction) -> Unit,
) {
    val content: @Composable () -> Unit = {
        if (running == action) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(label), maxLines = 1)
    }
    if (primary) {
        Button(onClick = { onClick(action) }, enabled = running == null, modifier = modifier) { content() }
    } else {
        OutlinedButton(onClick = { onClick(action) }, enabled = running == null, modifier = modifier) { content() }
    }
}

// ---------------------------------------------------------------------------------------------
// Logs
// ---------------------------------------------------------------------------------------------

@Composable
private fun LogsScreen(api: PortainerApi, environmentId: Int, containerId: String, name: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val logs = rememberLoad(api, environmentId, containerId) { api.logs(environmentId, containerId, LOG_TAIL) }
    RackScaffold(
        title = name,
        subtitle = stringResource(R.string.portainer_logs_subtitle, LOG_TAIL),
        onBack = onBack,
        actions = { RefreshButton(logs.reload) },
    ) { padding ->
        LoadPane(logs, Modifier.padding(padding)) { text ->
            if (text.isBlank()) {
                Box(Modifier.padding(padding)) { EmptyNote(stringResource(R.string.portainer_logs_empty)) }
            } else {
                val scroll = rememberScrollState()
                // Newest lines are at the end, so start there.
                LaunchedEffect(text, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                SelectionContainer(Modifier.fillMaxSize().padding(padding)) {
                    Text(
                        text,
                        modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------------------------

@Composable
private fun RefreshButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
    }
}

@Composable
private fun EmptyNote(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Status light, a title, an optional monospace line and a line of plain text. */
@Composable
private fun ListRow(light: Color, title: String, mono: String?, text: String, onClick: (() -> Unit)?) {
    Panel(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLight(light)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!mono.isNullOrBlank()) {
                    Text(
                        mono,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun PortainerContainer.light(): Color = when (state) {
    "running" -> if (status.contains("unhealthy", ignoreCase = true)) Led.warn else Led.ok
    "paused", "restarting", "removing" -> Led.warn
    "dead" -> Led.bad
    else -> Led.idle
}

@Composable
private fun stateLabel(state: String): String = when (state) {
    "running" -> stringResource(R.string.portainer_state_running)
    "exited" -> stringResource(R.string.portainer_state_exited)
    "paused" -> stringResource(R.string.portainer_state_paused)
    "restarting" -> stringResource(R.string.portainer_state_restarting)
    "created" -> stringResource(R.string.portainer_state_created)
    "dead" -> stringResource(R.string.portainer_state_dead)
    "removing" -> stringResource(R.string.portainer_state_removing)
    "" -> stringResource(R.string.portainer_state_unknown)
    else -> state
}

/** "8080 → 80/tcp" for published ports and "80/tcp" for the rest, without IPv4/IPv6 doubles. */
private fun portLines(ports: List<PortainerPort>): List<Pair<String, Boolean>> =
    ports.sortedWith(compareBy({ it.publicPort == 0 }, { it.privatePort }))
        .map {
            if (it.publicPort > 0) "${it.publicPort} → ${it.privatePort}/${it.type}" to true
            else "${it.privatePort}/${it.type}" to false
        }
        .distinct()

private fun formatWhen(epochSeconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochSeconds * 1000))

/** Runs [block] and gives null when it fails, without swallowing cancellation. */
private suspend fun <T> optional(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

/** Docker and Portainer explain errors in a JSON "message"; prefer that over the bare status. */
private fun Throwable.serverMessage(context: Context): String {
    if (this is ApiException && status != 401 && status != 403) {
        val message = try {
            Net.json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull
        } catch (e: Exception) {
            null
        }
        if (!message.isNullOrBlank()) return message
    }
    return userMessage(context)
}
