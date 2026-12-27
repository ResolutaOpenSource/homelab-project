package com.rackpocket.app.svc.jellyfin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.rackpocket.app.R
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.ui.kit.ConfirmDialog
import com.rackpocket.app.ui.kit.InfoRow
import com.rackpocket.app.ui.kit.Led
import com.rackpocket.app.ui.kit.Load
import com.rackpocket.app.ui.kit.LoadHandle
import com.rackpocket.app.ui.kit.LoadPane
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.SectionTitle
import com.rackpocket.app.ui.kit.StatTile
import com.rackpocket.app.ui.kit.color
import com.rackpocket.app.ui.kit.rememberLoad
import com.rackpocket.app.ui.kit.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

private const val SESSION_REFRESH_MS = 10_000L
private const val PAGE_SIZE = 60
private const val TICKS_PER_SECOND = 10_000_000L

// ---------------------------------------------------------------------------------------------
// Navigation inside the Jellyfin screen: a small stack of destinations on top of the overview.
// Each destination carries its own state, so going back shows it exactly as it was left.
// ---------------------------------------------------------------------------------------------

private sealed interface Dest {
    class Library(val pager: LibraryPager) : Dest
    class Detail(val item: JfItem) : Dest
}

/** State of the overview that should survive a visit to a library or an item. */
private class OverviewState {
    var sessions by mutableStateOf<List<JfSession>?>(null)
    val list = LazyListState()
}

/** What the overview shows besides the live sessions. Only [views] is essential. */
private data class OverviewData(
    val views: List<JfItem>,
    val counts: JfCounts?,
    val latest: List<JfItem>,
    val info: JfSystemInfo?,
)

@Composable
fun JellyfinScreen(profile: Profile, onBack: () -> Unit) {
    val api = remember(profile) { JellyfinApi(profile) }
    val stack = remember(profile.id) { mutableStateListOf<Dest>() }
    val overviewState = remember(profile.id) { OverviewState() }
    val overview = rememberLoad(api) { loadOverview(api) }

    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    val pop: () -> Unit = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    val openItem: (JfItem) -> Unit = { stack.add(Dest.Detail(it)) }

    when (val top = stack.lastOrNull()) {
        null -> Overview(
            profile = profile,
            api = api,
            state = overviewState,
            data = overview,
            onBack = onBack,
            onOpenLibrary = { stack.add(Dest.Library(LibraryPager(api, it))) },
            onOpenItem = openItem,
        )
        is Dest.Library -> LibraryScreen(api, top.pager, onBack = pop, onOpenItem = openItem)
        is Dest.Detail -> DetailScreen(api, top.item, onBack = pop, onOpenItem = openItem)
    }
}

private suspend fun loadOverview(api: JellyfinApi): OverviewData = coroutineScope {
    val views = async { api.views().filter { it.collectionType.lowercase() != "livetv" } }
    val counts = async { optional { api.counts() } }
    val latest = async { optional { api.latest() }.orEmpty() }
    val info = async { optional { api.systemInfo() } }
    OverviewData(views.await(), counts.await(), latest.await(), info.await())
}

/** Runs [block] and gives null when it fails, so one broken section does not take the screen down. */
private suspend fun <T> optional(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

// ---------------------------------------------------------------------------------------------
// Overview
// ---------------------------------------------------------------------------------------------

@Composable
private fun Overview(
    profile: Profile,
    api: JellyfinApi,
    state: OverviewState,
    data: LoadHandle<OverviewData>,
    onBack: () -> Unit,
    onOpenLibrary: (JfItem) -> Unit,
    onOpenItem: (JfItem) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Live sessions: fetched again every few seconds, but only while the screen is on show.
    if (api.isAdmin) {
        LaunchedEffect(api, lifecycleOwner) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val readable = refreshSessions(api, state)
                    if (!readable) break
                    delay(SESSION_REFRESH_MS)
                }
            }
        }
    }

    RackScaffold(
        title = profile.displayName,
        subtitle = api.userName.ifBlank { null },
        onBack = onBack,
        actions = {
            IconButton(onClick = {
                data.reload()
                if (api.isAdmin) scope.launch { refreshSessions(api, state) }
            }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
            }
        },
    ) { padding ->
        LoadPane(data, Modifier.padding(padding)) { content ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                state = state.list,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 1. Now playing (only when the account may list sessions)
                val sessions = state.sessions
                if (sessions != null) {
                    item(key = "now-title") { SectionTitle(stringResource(R.string.jellyfin_now_playing)) }
                    if (sessions.isEmpty()) {
                        item(key = "now-empty") {
                            Panel {
                                Text(
                                    stringResource(R.string.jellyfin_now_playing_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(sessions, key = { "session-" + it.id }) { session ->
                            SessionCard(api, session, onOpenItem)
                        }
                    }
                }

                // 2. Library totals
                val counts = content.counts
                if (counts != null) {
                    val tiles = listOf(
                        R.string.jellyfin_movies to counts.movies,
                        R.string.jellyfin_series to counts.series,
                        R.string.jellyfin_episodes to counts.episodes,
                        R.string.jellyfin_albums to counts.albums,
                        R.string.jellyfin_songs to counts.songs,
                    ).filter { it.second > 0 }
                    if (tiles.isNotEmpty()) {
                        item(key = "totals-title") { SectionTitle(stringResource(R.string.jellyfin_totals)) }
                        item(key = "totals") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                tiles.chunked(3).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        row.forEach { (label, value) ->
                                            StatTile(stringResource(label), formatCount(value), Modifier.weight(1f))
                                        }
                                        // Keeps tiles of a short last row the same width as the others.
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Libraries
                item(key = "libraries-title") { SectionTitle(stringResource(R.string.jellyfin_libraries)) }
                if (content.views.isEmpty()) {
                    item(key = "libraries-empty") {
                        Panel {
                            Text(
                                stringResource(R.string.jellyfin_libraries_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(content.views, key = { "view-" + it.id }) { view ->
                        Panel(onClick = { onOpenLibrary(view) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    libraryIcon(view.collectionType),
                                    contentDescription = null,
                                    tint = ServiceKind.JELLYFIN.color,
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        view.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        stringResource(libraryKindLabel(view.collectionType)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Recently added
                if (content.latest.isNotEmpty()) {
                    item(key = "latest-title") { SectionTitle(stringResource(R.string.jellyfin_recently_added)) }
                    item(key = "latest") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(content.latest, key = { it.id }) { item ->
                                PosterCard(api, item, Modifier.width(112.dp), onClick = { onOpenItem(item) })
                            }
                        }
                    }
                }

                // 6. Server
                item(key = "server-title") { SectionTitle(stringResource(R.string.jellyfin_server)) }
                item(key = "server") { ServerPanel(api, content.info) }
            }
        }
    }
}

/** Updates the session list. Returns false when this account is not allowed to see sessions. */
private suspend fun refreshSessions(api: JellyfinApi, state: OverviewState): Boolean = try {
    val sessions = api.nowPlayingOrNull()
    state.sessions = sessions
    sessions != null
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    // A passing network hiccup: keep what is on screen and try again on the next round.
    true
}

@Composable
private fun SessionCard(api: JellyfinApi, session: JfSession, onOpenItem: (JfItem) -> Unit) {
    val item = session.nowPlayingItem ?: return
    val accent = ServiceKind.JELLYFIN.color
    val paused = session.playState.isPaused
    val position = session.playState.positionTicks.coerceAtLeast(0)
    val runtime = item.runTimeTicks

    Panel(onClick = { onOpenItem(item) }) {
        Row {
            Poster(api.posterUrl(item, 240), item.name, Modifier.width(56.dp).aspectRatio(2f / 3f))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    sessionTitle(item),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.isEpisode && item.seriesName.isNotBlank() && item.name.isNotBlank()) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    listOf(session.userName, session.deviceName, session.client)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                if (runtime > 0) {
                    LinearProgressIndicator(
                        progress = { (position.toFloat() / runtime.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = if (paused) Led.idle else accent,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (paused) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (paused) Led.warn else Led.ok,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(if (paused) R.string.jellyfin_paused else R.string.jellyfin_playing),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (runtime > 0) "${formatClock(position)} / ${formatClock(runtime)}" else formatClock(position),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        stringResource(playMethodLabel(session)),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (session.isTranscoding) Led.warn else Led.ok,
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerPanel(api: JellyfinApi, info: JfSystemInfo?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirming by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    Panel {
        if (info == null) {
            Text(
                stringResource(R.string.jellyfin_server_unknown),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (info.serverName.isNotBlank()) InfoRow(stringResource(R.string.jellyfin_server_name), info.serverName)
            if (info.version.isNotBlank()) InfoRow(stringResource(R.string.jellyfin_server_version), info.version)
            if (info.os.isNotBlank()) InfoRow(stringResource(R.string.jellyfin_server_os), info.os)
        }
        if (api.userName.isNotBlank()) {
            InfoRow(
                stringResource(R.string.jellyfin_signed_in_as),
                if (api.isAdmin) stringResource(R.string.jellyfin_user_admin, api.userName) else api.userName,
            )
        }
        if (api.isAdmin) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { confirming = true }, enabled = !scanning) {
                Text(stringResource(R.string.jellyfin_scan))
            }
            message?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirming) {
        ConfirmDialog(
            title = stringResource(R.string.jellyfin_scan_title),
            text = stringResource(R.string.jellyfin_scan_text),
            confirmLabel = stringResource(R.string.jellyfin_scan_confirm),
            destructive = false,
            onDismiss = { confirming = false },
            onConfirm = {
                confirming = false
                scanning = true
                message = null
                scope.launch {
                    try {
                        api.scanLibraries()
                        failed = false
                        message = context.getString(R.string.jellyfin_scan_started)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed = true
                        message = e.userMessage(context)
                    } finally {
                        scanning = false
                    }
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// One library: paged poster grid with search
// ---------------------------------------------------------------------------------------------

/** Loads a library page by page and remembers where the grid was scrolled to. */
private class LibraryPager(private val api: JellyfinApi, val view: JfItem) {
    var query by mutableStateOf("")
    var items by mutableStateOf(emptyList<JfItem>())
        private set
    var total by mutableStateOf(-1)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)

    /** The search text the current [items] belong to; null before the first load. */
    var appliedQuery: String? = null
        private set
    var grid by mutableStateOf(LazyGridState())
        private set

    private val exhausted: Boolean get() = total >= 0 && items.size >= total

    /** The number of loaded items when another page should be fetched now, otherwise -1. */
    fun wantedOffset(): Int {
        if (busy || error != null || exhausted) return -1
        val lastVisible = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        return if (lastVisible >= items.size - PAGE_SIZE / 3) items.size else -1
    }

    fun restart() {
        appliedQuery = query
        items = emptyList()
        total = -1
        error = null
        // A fresh list starts at the top.
        grid = LazyGridState()
    }

    suspend fun loadMore() {
        if (busy || exhausted) return
        busy = true
        try {
            val page = api.libraryItems(view, appliedQuery.orEmpty(), items.size, PAGE_SIZE)
            val known = items.mapTo(HashSet()) { it.id }
            val fresh = page.items.filter { it.id.isNotEmpty() && known.add(it.id) }
            items = items + fresh
            // An empty page ends the list even if the server's total says otherwise.
            total = if (fresh.isEmpty()) items.size else maxOf(page.totalRecordCount, items.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        } finally {
            busy = false
        }
    }
}

@Composable
private fun LibraryScreen(api: JellyfinApi, pager: LibraryPager, onBack: () -> Unit, onOpenItem: (JfItem) -> Unit) {
    val context = LocalContext.current
    val square = pager.view.collectionType.lowercase() in setOf("music", "playlists", "musicvideos")

    LaunchedEffect(pager, pager.query) {
        if (pager.appliedQuery != pager.query) {
            // Wait for a pause in typing before asking the server.
            if (pager.appliedQuery != null) delay(350)
            pager.restart()
        }
        snapshotFlow { pager.wantedOffset() }.collect { if (it >= 0) pager.loadMore() }
    }

    RackScaffold(
        title = pager.view.name,
        subtitle = if (pager.total >= 0) {
            pluralStringResource(R.plurals.jellyfin_items, pager.total, formatCount(pager.total))
        } else {
            null
        },
        onBack = onBack,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = pager.query,
                onValueChange = { pager.query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.jellyfin_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (pager.query.isNotEmpty()) {
                        IconButton(onClick = { pager.query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.jellyfin_search_clear))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )

            val error = pager.error
            when {
                pager.items.isEmpty() && error != null -> CenteredMessage(
                    text = error.userMessage(context),
                    isError = true,
                    onRetry = { pager.error = null },
                )
                pager.items.isEmpty() && pager.total == 0 -> CenteredMessage(
                    text = if (pager.appliedQuery.isNullOrBlank()) {
                        stringResource(R.string.jellyfin_library_empty)
                    } else {
                        stringResource(R.string.jellyfin_search_empty, pager.appliedQuery.orEmpty().trim())
                    },
                )
                pager.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    state = pager.grid,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(pager.items, key = { it.id }) { item ->
                        PosterCard(api, item, Modifier.fillMaxWidth(), square = square, onClick = { onOpenItem(item) })
                    }
                    if (pager.busy || error != null) {
                        item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (error != null) {
                                    Text(
                                        error.userMessage(context),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(onClick = { pager.error = null }) { Text(stringResource(R.string.retry)) }
                                } else {
                                    CircularProgressIndicator(Modifier.size(28.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(text: String, isError: Boolean = false, onRetry: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Item detail
// ---------------------------------------------------------------------------------------------

@Composable
private fun DetailScreen(api: JellyfinApi, initial: JfItem, onBack: () -> Unit, onOpenItem: (JfItem) -> Unit) {
    val context = LocalContext.current
    // What the list already knew is shown at once; the full record replaces it when it arrives.
    val full = rememberLoad(initial.id) { api.item(initial.id) }
    val shown = full.value ?: initial
    val seasons = rememberLoad(initial.id, initial.type) {
        if (initial.isSeries) api.seasons(initial.id) else emptyList()
    }
    val listState = remember(initial.id) { LazyListState() }

    RackScaffold(
        title = if (shown.isEpisode && shown.seriesName.isNotBlank()) shown.seriesName else shown.name,
        subtitle = if (shown.isEpisode) shown.episodeCode else null,
        onBack = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val backdrop = api.backdropUrl(shown)
            if (backdrop != null) {
                item(key = "backdrop") {
                    AsyncImage(
                        model = backdrop,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                }
            }

            item(key = "header") {
                Row(Modifier.padding(horizontal = 16.dp).padding(top = if (backdrop == null) 8.dp else 4.dp)) {
                    Poster(api.posterUrl(shown), shown.name, Modifier.width(112.dp).aspectRatio(2f / 3f))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            shown.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val byline = listOfNotNull(
                            shown.seriesName.takeIf { shown.isEpisode && it.isNotBlank() },
                            shown.episodeCode,
                            shown.albumArtist.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (byline.isNotEmpty()) {
                            Text(
                                byline,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        val facts = listOfNotNull(
                            shown.productionYear.takeIf { it > 0 }?.toString(),
                            formatRuntime(shown.runTimeTicks),
                            shown.officialRating.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (facts.isNotEmpty()) {
                            Text(facts, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (shown.communityRating > 0) {
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = stringResource(R.string.jellyfin_rating),
                                    modifier = Modifier.size(18.dp),
                                    tint = Led.warn,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    String.format(Locale.getDefault(), "%.1f", shown.communityRating),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        shown.userData?.let { data ->
                            Spacer(Modifier.height(6.dp))
                            WatchedMark(data, isContainer = shown.isSeries || shown.type == "Season")
                        }
                    }
                }
            }

            if (shown.genres.isNotEmpty()) {
                item(key = "genres") {
                    Text(
                        shown.genres.joinToString(" · "),
                        modifier = Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ServiceKind.JELLYFIN.color,
                    )
                }
            }

            if (shown.overview.isNotBlank()) {
                item(key = "overview") {
                    Panel(Modifier.padding(horizontal = 16.dp)) {
                        Text(shown.overview, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            (full.state as? Load.Failed)?.let { failure ->
                item(key = "detail-error") {
                    Panel(Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            failure.error.userMessage(context),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = full.reload) { Text(stringResource(R.string.retry)) }
                    }
                }
            }

            if (initial.isSeries) {
                item(key = "seasons-title") {
                    SectionTitle(stringResource(R.string.jellyfin_seasons), Modifier.padding(horizontal = 16.dp))
                }
                when (val state = seasons.state) {
                    is Load.Ready -> {
                        if (state.value.isEmpty()) {
                            item(key = "seasons-empty") {
                                Panel(Modifier.padding(horizontal = 16.dp)) {
                                    Text(
                                        stringResource(R.string.jellyfin_seasons_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        items(state.value, key = { "season-" + it.id }) { season ->
                            SeasonBlock(api, initial.id, season, onOpenItem)
                        }
                    }
                    is Load.Failed -> item(key = "seasons-error") {
                        Panel(Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                state.error.userMessage(context),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = seasons.reload) { Text(stringResource(R.string.retry)) }
                        }
                    }
                    Load.Busy -> item(key = "seasons-busy") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp))
                        }
                    }
                }
            }
        }
    }
}

/** A season that unfolds into its episodes when tapped. */
@Composable
private fun SeasonBlock(api: JellyfinApi, seriesId: String, season: JfItem, onOpenItem: (JfItem) -> Unit) {
    var expanded by rememberSaveable(season.id) { mutableStateOf(false) }

    Panel(Modifier.padding(horizontal = 16.dp), onClick = { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    season.name.ifBlank { stringResource(R.string.jellyfin_season_unnamed) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                season.userData?.let { WatchedMark(it, isContainer = true) }
            }
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.jellyfin_collapse else R.string.jellyfin_expand,
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            val episodes = rememberLoad(seriesId, season.id) { api.episodes(seriesId, season.id) }
            Spacer(Modifier.height(8.dp))
            when (val state = episodes.state) {
                is Load.Ready -> {
                    if (state.value.isEmpty()) {
                        Text(
                            stringResource(R.string.jellyfin_episodes_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.value.forEach { episode -> EpisodeRow(episode, onClick = { onOpenItem(episode) }) }
                }
                is Load.Failed -> {
                    Text(
                        state.error.userMessage(LocalContext.current),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = episodes.reload) { Text(stringResource(R.string.retry)) }
                }
                Load.Busy -> Box(
                    Modifier.fillMaxWidth().padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: JfItem, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (episode.indexNumber >= 0) episode.indexNumber.toString() else "–",
            modifier = Modifier.width(32.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(
                episode.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            formatRuntime(episode.runTimeTicks)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (episode.userData?.played == true) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = stringResource(R.string.jellyfin_watched),
                modifier = Modifier.size(18.dp),
                tint = Led.ok,
            )
        }
    }
}

/** "Watched", "Not watched" or, for series and seasons, how many episodes are left. */
@Composable
private fun WatchedMark(data: JfUserData, isContainer: Boolean) {
    val watched = data.played
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (watched) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = Led.ok)
            Spacer(Modifier.width(4.dp))
        }
        Text(
            when {
                watched -> stringResource(R.string.jellyfin_watched)
                isContainer && data.unplayedItemCount > 0 -> pluralStringResource(
                    R.plurals.jellyfin_unwatched_count,
                    data.unplayedItemCount,
                    data.unplayedItemCount,
                )
                else -> stringResource(R.string.jellyfin_unwatched)
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (watched) Led.ok else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Posters
// ---------------------------------------------------------------------------------------------

/** An image with a neutral placeholder underneath, shown while loading or when there is no picture. */
@Composable
private fun Poster(url: String?, description: String?, modifier: Modifier = Modifier, placeholder: ImageVector = Icons.Outlined.Movie) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            placeholder,
            contentDescription = if (url == null) description else null,
            tint = MaterialTheme.colorScheme.outline,
        )
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun PosterCard(api: JellyfinApi, item: JfItem, modifier: Modifier = Modifier, square: Boolean = false, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Poster(
            url = api.posterUrl(item, 420),
            description = null,
            modifier = Modifier.fillMaxWidth().aspectRatio(if (square) 1f else 2f / 3f),
            placeholder = if (square) Icons.Outlined.LibraryMusic else Icons.Outlined.Movie,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (item.isEpisode && item.seriesName.isNotBlank()) item.seriesName else item.name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val caption = when {
            item.isEpisode -> item.episodeCode
            item.albumArtist.isNotBlank() -> item.albumArtist
            item.productionYear > 0 -> item.productionYear.toString()
            else -> null
        }
        if (caption != null) {
            Text(
                caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Small helpers
// ---------------------------------------------------------------------------------------------

private fun formatCount(value: Int): String = NumberFormat.getIntegerInstance().format(value)

/** Position on a player clock: "1:02:07" or "4:35". */
private fun formatClock(ticks: Long): String {
    val seconds = ticks / TICKS_PER_SECOND
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/** Length in words ("1 h 42 min"), or null when the server does not know it. */
@Composable
private fun formatRuntime(ticks: Long): String? {
    if (ticks <= 0) return null
    val minutes = ((ticks / TICKS_PER_SECOND) + 30) / 60
    val h = (minutes / 60).toInt()
    val m = (minutes % 60).toInt()
    return when {
        h > 0 && m > 0 -> stringResource(R.string.jellyfin_runtime_hours_minutes, h, m)
        h > 0 -> stringResource(R.string.jellyfin_runtime_hours, h)
        m > 0 -> stringResource(R.string.jellyfin_runtime_minutes, m)
        else -> stringResource(R.string.jellyfin_runtime_under_minute)
    }
}

/** "Series name S01E02" for episodes, the plain name (with year) for everything else. */
private fun sessionTitle(item: JfItem): String = when {
    item.isEpisode && item.seriesName.isNotBlank() -> listOfNotNull(item.seriesName, item.episodeCode).joinToString(" ")
    item.productionYear > 0 -> "${item.name} (${item.productionYear})"
    else -> item.name
}

private fun playMethodLabel(session: JfSession): Int = when {
    session.isTranscoding -> R.string.jellyfin_method_transcode
    session.playState.playMethod == "DirectStream" -> R.string.jellyfin_method_direct_stream
    else -> R.string.jellyfin_method_direct_play
}

private fun libraryIcon(collectionType: String): ImageVector = when (collectionType.lowercase()) {
    "movies" -> Icons.Outlined.Movie
    "tvshows" -> Icons.Outlined.Tv
    "music", "musicvideos", "playlists" -> Icons.Outlined.LibraryMusic
    "boxsets", "homevideos", "photos" -> Icons.Outlined.Collections
    else -> Icons.Outlined.Folder
}

private fun libraryKindLabel(collectionType: String): Int = when (collectionType.lowercase()) {
    "movies" -> R.string.jellyfin_kind_movies
    "tvshows" -> R.string.jellyfin_kind_tvshows
    "music" -> R.string.jellyfin_kind_music
    "musicvideos" -> R.string.jellyfin_kind_musicvideos
    "books" -> R.string.jellyfin_kind_books
    "boxsets" -> R.string.jellyfin_kind_boxsets
    "homevideos", "photos" -> R.string.jellyfin_kind_homevideos
    "playlists" -> R.string.jellyfin_kind_playlists
    else -> R.string.jellyfin_kind_mixed
}
