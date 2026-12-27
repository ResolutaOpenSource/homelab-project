package com.rackpocket.app.svc.gitea

import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rackpocket.app.R
import com.rackpocket.app.ui.kit.LoadPane
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.formatBytes
import com.rackpocket.app.ui.kit.rememberLoad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PAGE = 30

/** Files larger than this are not downloaded for preview. */
private const val MAX_FETCH_BYTES = 1024L * 1024L

/** At most this much text is put on screen. */
private const val MAX_SHOWN_CHARS = 100_000
private const val MAX_SHOWN_LINES = 2_000

private const val TAB_FILES = 0
private const val TAB_COMMITS = 1
private const val TAB_ISSUES = 2
private const val TAB_PULLS = 3

/** One repository: files, commits, open issues and open pull requests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RepoScreen(api: GiteaApi, repo: GiteaRepo, onBack: () -> Unit) {
    val context = LocalContext.current
    var tab by rememberSaveable(repo.id) { mutableIntStateOf(TAB_FILES) }
    var branch by rememberSaveable(repo.id) { mutableStateOf(repo.defaultBranch) }
    var path by rememberSaveable(repo.id) { mutableStateOf("") }
    var viewing by remember(repo.id) { mutableStateOf<GiteaContent?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    val ref = branch.takeIf { it.isNotBlank() }
    val branches = rememberLoad(repo.id, refresh) { api.branches(repo) }
    val commits = remember(repo.id, branch, refresh) {
        Pager<GiteaCommit>({ it.sha }) { page -> api.commits(repo, ref, page, PAGE) }
    }
    val issues = remember(repo.id, refresh) {
        Pager<GiteaIssue>({ it.number }) { page -> api.issues(repo, pulls = false, page = page, limit = PAGE) }
    }
    val pulls = remember(repo.id, refresh) {
        Pager<GiteaIssue>({ it.number }) { page -> api.issues(repo, pulls = true, page = page, limit = PAGE) }
    }

    val file = viewing
    if (file != null) {
        BackHandler { viewing = null }
        FileScreen(api = api, repo = repo, entry = file, ref = ref, onBack = { viewing = null })
        return
    }

    // Back climbs out of sub-folders first; the caller handles leaving the repository.
    BackHandler(enabled = tab == TAB_FILES && path.isNotEmpty()) { path = path.substringBeforeLast('/', "") }

    RackScaffold(
        title = repo.name,
        subtitle = repo.ownerName,
        onBack = onBack,
        actions = {
            IconButton(onClick = { refresh++ }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
            }
            IconButton(onClick = { openInBrowser(context, repo.htmlUrl) }) {
                Icon(Icons.Default.OpenInBrowser, contentDescription = stringResource(R.string.gitea_open_browser))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val labels = listOf(
                stringResource(R.string.gitea_tab_files),
                stringResource(R.string.gitea_tab_commits),
                if (repo.openIssues > 0) stringResource(R.string.gitea_tab_issues_count, repo.openIssues)
                else stringResource(R.string.gitea_tab_issues),
                if (repo.openPulls > 0) stringResource(R.string.gitea_tab_pulls_count, repo.openPulls)
                else stringResource(R.string.gitea_tab_pulls),
            )
            PrimaryScrollableTabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.background,
                edgePadding = 8.dp,
            ) {
                labels.forEachIndexed { index, label ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label, maxLines = 1) })
                }
            }

            val usesBranch = tab == TAB_FILES || tab == TAB_COMMITS
            if (usesBranch && !repo.empty) {
                BranchPicker(
                    current = branch,
                    choices = branches.value.orEmpty().map { it.name },
                    onPick = {
                        if (it != branch) {
                            branch = it
                            path = "" // the folder may not exist on the other branch
                        }
                    },
                )
            }

            when {
                usesBranch && repo.empty -> Notice(stringResource(R.string.gitea_repo_empty))
                tab == TAB_FILES -> FilesTab(
                    api = api,
                    repo = repo,
                    ref = ref,
                    path = path,
                    refresh = refresh,
                    onPath = { path = it },
                    onFile = { viewing = it },
                )
                tab == TAB_COMMITS -> PagedList(
                    pager = commits,
                    key = { it.sha },
                    emptyText = stringResource(R.string.gitea_commits_empty),
                ) { CommitRow(it) }
                tab == TAB_ISSUES -> PagedList(
                    pager = issues,
                    key = { it.number },
                    emptyText = stringResource(R.string.gitea_issues_empty),
                ) { IssueRow(it) }
                else -> PagedList(
                    pager = pulls,
                    key = { it.number },
                    emptyText = stringResource(R.string.gitea_pulls_empty),
                ) { IssueRow(it) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Branches
// ---------------------------------------------------------------------------------------------

@Composable
private fun BranchPicker(current: String, choices: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp)) {
        Surface(
            onClick = { open = true },
            enabled = choices.isNotEmpty(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.AccountTree,
                    contentDescription = stringResource(R.string.gitea_branch),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    current.ifBlank { stringResource(R.string.gitea_branch) },
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (choices.isNotEmpty()) Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { name ->
                DropdownMenuItem(
                    text = {
                        Text(
                            name,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (name == current) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        open = false
                        onPick(name)
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Files
// ---------------------------------------------------------------------------------------------

@Composable
private fun FilesTab(
    api: GiteaApi,
    repo: GiteaRepo,
    ref: String?,
    path: String,
    refresh: Int,
    onPath: (String) -> Unit,
    onFile: (GiteaContent) -> Unit,
) {
    val context = LocalContext.current
    val listing = rememberLoad(repo.id, ref, path, refresh) {
        api.folder(repo, path, ref).sortedWith(
            compareBy<GiteaContent> { !it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )
    }
    Column(Modifier.fillMaxSize()) {
        Breadcrumb(root = repo.name, path = path, onPath = onPath)
        LoadPane(listing) { entries ->
            if (entries.isEmpty()) {
                Notice(stringResource(R.string.gitea_dir_empty))
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries, key = { it.path.ifEmpty { it.name } }) { entry ->
                        EntryRow(entry) {
                            when (entry.type) {
                                "dir" -> onPath(entry.path)
                                // A submodule lives in another repository; its page explains where.
                                "submodule" -> openInBrowser(context, entry.htmlUrl)
                                else -> onFile(entry)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "repo / src / main" where every part jumps back to that folder. */
@Composable
private fun Breadcrumb(root: String, path: String, onPath: (String) -> Unit) {
    val parts = path.split('/').filter { it.isNotEmpty() }
    val scroll = rememberScrollState(Int.MAX_VALUE) // start at the end, where the current folder is
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crumb(root, current = parts.isEmpty()) { onPath("") }
        parts.forEachIndexed { index, part ->
            Text("/", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
            Crumb(part, current = index == parts.lastIndex) { onPath(parts.take(index + 1).joinToString("/")) }
        }
    }
}

@Composable
private fun Crumb(text: String, current: Boolean, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier.clickable(enabled = !current, onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        fontFamily = FontFamily.Monospace,
        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
        color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
        maxLines = 1,
    )
}

@Composable
private fun EntryRow(entry: GiteaContent, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (entry.type) {
                    "dir" -> Icons.Default.Folder
                    "symlink", "submodule" -> Icons.Default.Link
                    else -> Icons.Default.InsertDriveFile
                },
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (entry.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                entry.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.type == "file") {
                Spacer(Modifier.width(12.dp))
                Text(
                    formatBytes(entry.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// File preview
// ---------------------------------------------------------------------------------------------

private sealed interface Preview {
    data class Plain(val text: String, val clipped: Boolean, val size: Long) : Preview
    data class Binary(val size: Long) : Preview
    data class TooLarge(val size: Long) : Preview
    data object Empty : Preview
    data object Unavailable : Preview
}

private suspend fun loadPreview(api: GiteaApi, repo: GiteaRepo, entry: GiteaContent, ref: String?): Preview {
    if (entry.type != "file") return Preview.Unavailable
    if (entry.size > MAX_FETCH_BYTES) return Preview.TooLarge(entry.size)
    val file = api.file(repo, entry.path, ref)
    if (file.type.isNotEmpty() && file.type != "file") return Preview.Unavailable
    val encoded = file.content ?: return if (file.size > 0) Preview.TooLarge(file.size) else Preview.Empty
    return withContext(Dispatchers.Default) {
        val bytes = if (file.encoding == null || file.encoding.equals("base64", ignoreCase = true)) {
            try {
                Base64.decode(encoded, Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                return@withContext Preview.Unavailable
            }
        } else {
            encoded.toByteArray(Charsets.UTF_8)
        }
        when {
            bytes.isEmpty() -> Preview.Empty
            // Same rule of thumb git uses: a NUL byte near the start means "not text".
            (0 until minOf(bytes.size, 8000)).any { bytes[it] == 0.toByte() } -> Preview.Binary(bytes.size.toLong())
            else -> {
                val full = String(bytes, Charsets.UTF_8)
                var end = minOf(full.length, MAX_SHOWN_CHARS)
                var lines = 0
                for (i in 0 until end) {
                    if (full[i] == '\n' && ++lines >= MAX_SHOWN_LINES) {
                        end = i
                        break
                    }
                }
                // Tabs render with no width in Compose text, so expand them.
                Preview.Plain(full.substring(0, end).replace("\r\n", "\n").replace("\t", "    "), end < full.length, bytes.size.toLong())
            }
        }
    }
}

@Composable
private fun FileScreen(api: GiteaApi, repo: GiteaRepo, entry: GiteaContent, ref: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val preview = rememberLoad(repo.id, entry.path, ref) { loadPreview(api, repo, entry, ref) }
    RackScaffold(
        title = entry.name,
        subtitle = "${repo.title} · ${entry.path}",
        onBack = onBack,
        actions = {
            if (!entry.htmlUrl.isNullOrBlank()) {
                IconButton(onClick = { openInBrowser(context, entry.htmlUrl) }) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = stringResource(R.string.gitea_open_browser))
                }
            }
        },
    ) { padding ->
        LoadPane(preview, Modifier.padding(padding)) { result ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                when (result) {
                    is Preview.Plain -> {
                        if (result.clipped) {
                            Text(
                                stringResource(R.string.gitea_file_clipped, formatBytes(result.size)),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            modifier = Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            SelectionContainer {
                                Text(
                                    result.text,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    is Preview.Binary -> Notice(stringResource(R.string.gitea_file_binary, formatBytes(result.size)))
                    is Preview.TooLarge -> Notice(stringResource(R.string.gitea_file_too_large, formatBytes(result.size)))
                    Preview.Empty -> Notice(stringResource(R.string.gitea_file_empty))
                    Preview.Unavailable -> Notice(stringResource(R.string.gitea_file_unavailable))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Commits, issues and pull requests
// ---------------------------------------------------------------------------------------------

@Composable
private fun CommitRow(commit: GiteaCommit) {
    val context = LocalContext.current
    Panel(onClick = { openInBrowser(context, commit.htmlUrl) }) {
        Text(
            commit.commit.message.trim().lineSequence().firstOrNull().orEmpty(),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val author = commit.author?.login?.takeIf { it.isNotBlank() } ?: commit.commit.author.name
            Text(
                listOfNotNull(author.takeIf { it.isNotBlank() }, relativeTime(commit.commit.author.date)).joinToString(" · "),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                commit.sha.take(7),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun IssueRow(issue: GiteaIssue) {
    val context = LocalContext.current
    Panel(onClick = { openInBrowser(context, issue.htmlUrl) }) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                "#${issue.number}",
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                issue.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (issue.labels.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                issue.labels.forEach { Tag(it.name, labelColor(it.color)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(
                    issue.user?.login?.takeIf { it.isNotBlank() },
                    relativeTime(issue.updatedAt.ifBlank { issue.createdAt }),
                ).joinToString(" · "),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (issue.comments > 0) {
                Spacer(Modifier.width(12.dp))
                Icon(
                    Icons.Default.ChatBubbleOutline,
                    contentDescription = pluralStringResource(R.plurals.gitea_comments, issue.comments, issue.comments),
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(issue.comments.toString(), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
