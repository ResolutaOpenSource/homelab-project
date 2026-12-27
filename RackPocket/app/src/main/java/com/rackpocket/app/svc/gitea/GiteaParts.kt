package com.rackpocket.app.svc.gitea

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.rackpocket.app.R
import com.rackpocket.app.ui.kit.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.OffsetDateTime

// ---------------------------------------------------------------------------------------------
// Paged lists
// ---------------------------------------------------------------------------------------------

/**
 * Loads a server list page by page (pages start at 1). Servers may cap the page size below what was
 * asked, so the end is detected from the answers: an empty page, a page with nothing new, or a page
 * shorter than the first one.
 */
@Stable
internal class Pager<T>(private val idOf: (T) -> Any, private val fetch: suspend (page: Int) -> List<T>) {
    val items = mutableStateListOf<T>()
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var done by mutableStateOf(false)
        private set

    private var page = 0
    private var firstPageSize = 0
    private val seen = HashSet<Any>()
    private var generation = 0

    suspend fun loadNext() {
        if (loading || done) return
        val mine = generation
        loading = true
        error = null
        try {
            val batch = fetch(page + 1)
            if (mine != generation) return
            val fresh = batch.filter { seen.add(idOf(it)) }
            page++
            if (page == 1) firstPageSize = batch.size
            items += fresh
            if (fresh.isEmpty() || batch.size < firstPageSize) done = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (mine == generation) error = e
        } finally {
            if (mine == generation) loading = false
        }
    }

    /** Forgets everything; the next [loadNext] starts again at the first page. */
    fun reset() {
        generation++
        items.clear()
        seen.clear()
        page = 0
        firstPageSize = 0
        done = false
        error = null
        loading = false
    }
}

/**
 * A list fed by a [Pager]. More items are fetched when the last row scrolls into view.
 * [visible] may be a filtered view of the pager's items.
 */
@Composable
internal fun <T : Any> PagedList(
    pager: Pager<T>,
    emptyText: String,
    key: (T) -> Any,
    modifier: Modifier = Modifier,
    visible: List<T> = pager.items,
    state: LazyListState = rememberLazyListState(),
    header: LazyListScope.() -> Unit = {},
    row: @Composable (T) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(pager) {
        if (pager.items.isEmpty()) pager.loadNext()
    }
    LazyColumn(
        modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        header()
        items(visible, key = key) { row(it) }
        val error = pager.error
        when {
            error != null -> item(key = "paged-error") {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        error.userMessage(context),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { scope.launch { pager.loadNext() } }) { Text(stringResource(R.string.retry)) }
                }
            }
            !pager.done -> item(key = "paged-more") {
                // Being composed means the end of the list is on screen: fetch the next page.
                LaunchedEffect(pager, pager.items.size) { pager.loadNext() }
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    if (pager.items.isNotEmpty()) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.gitea_loading_more),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            visible.isEmpty() -> item(key = "paged-empty") { Notice(emptyText) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Small pieces
// ---------------------------------------------------------------------------------------------

/** Centered, muted message for empty lists and things that cannot be shown. */
@Composable
internal fun Notice(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** Round avatar; the first letter of [name] shows until (or unless) the picture loads. */
@Composable
internal fun Avatar(url: String, name: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
            AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** Small rounded tag, used for repository markers and issue labels. */
@Composable
internal fun Tag(text: String, color: Color? = null) {
    val background = color ?: MaterialTheme.colorScheme.surfaceContainerHighest
    val foreground = when {
        color == null -> MaterialTheme.colorScheme.onSurfaceVariant
        color.luminance() > 0.5f -> Color.Black
        else -> Color.White
    }
    Text(
        text,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(background).padding(horizontal = 7.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = foreground,
        maxLines = 1,
    )
}

/** Gitea sends label colours as "rrggbb", with or without a leading '#'. */
internal fun labelColor(raw: String): Color? {
    val hex = raw.trim().removePrefix("#")
    if (hex.length != 6) return null
    return hex.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}

/** "3 days ago" for an ISO-8601 timestamp, or null when it is missing or unreadable. */
internal fun relativeTime(iso: String): String? {
    if (iso.isBlank()) return null
    val millis = runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull() ?: return null
    if (millis <= 0) return null // Gitea's "never" is year 1
    return DateUtils.getRelativeTimeSpanString(
        millis,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()
}

/** Opens a web page the server pointed to. Only http(s) links are followed. */
internal fun openInBrowser(context: Context, url: String?) {
    val link = url?.trim().orEmpty()
    val ok = link.startsWith("http://", true) || link.startsWith("https://", true)
    try {
        if (!ok) throw IllegalArgumentException()
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(context, R.string.gitea_no_browser, Toast.LENGTH_SHORT).show()
    }
}
