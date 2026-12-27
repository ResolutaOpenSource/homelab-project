package com.rackpocket.app.svc.gitea

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rackpocket.app.R
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.ui.kit.Load
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.StatTile
import com.rackpocket.app.ui.kit.StatusLight
import com.rackpocket.app.ui.kit.color
import com.rackpocket.app.ui.kit.rememberLoad
import kotlinx.coroutines.launch

private const val REPO_PAGE = 30

/** Entry point: the repository list, or the detail of the repository that was opened from it. */
@Composable
internal fun GiteaScreen(profile: Profile, onBack: () -> Unit) {
    val api = remember(profile.id, profile.endpoint, profile.credentials) { GiteaApi(profile) }
    // Kept here so the list and its scroll position survive a visit to a repository.
    val repos = remember(api) { Pager<GiteaRepo>({ it.id }) { page -> api.myRepos(page, REPO_PAGE) } }
    val listState = rememberLazyListState()
    val me = rememberLoad(api) { api.me() }
    var query by rememberSaveable { mutableStateOf("") }
    var opened by remember(api) { mutableStateOf<GiteaRepo?>(null) }

    val repo = opened
    if (repo != null) {
        BackHandler { opened = null }
        RepoScreen(api = api, repo = repo, onBack = { opened = null })
        return
    }

    val scope = rememberCoroutineScope()
    val shown by remember(repos) {
        derivedStateOf {
            val q = query.trim()
            if (q.isEmpty()) repos.items.toList()
            else repos.items.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.description.contains(q, ignoreCase = true) ||
                    it.language.contains(q, ignoreCase = true)
            }
        }
    }

    RackScaffold(
        title = profile.displayName,
        subtitle = ServiceKind.GITEA.title,
        onBack = onBack,
        actions = {
            IconButton(onClick = {
                me.reload()
                repos.reset()
                scope.launch { repos.loadNext() }
            }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.gitea_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.gitea_search_clear))
                        }
                    }
                },
            )
            PagedList(
                pager = repos,
                visible = shown,
                state = listState,
                key = { it.id },
                emptyText = stringResource(
                    if (query.isBlank()) R.string.gitea_repos_empty else R.string.gitea_repos_no_match,
                ),
                header = {
                    val user = (me.state as? Load.Ready)?.value
                    if (user != null && query.isBlank()) {
                        item(key = "me") {
                            UserHeader(
                                user = user,
                                host = profile.endpoint.host,
                                repoCount = repos.items.size.toString() + if (repos.done) "" else "+",
                            )
                        }
                    }
                },
            ) { item ->
                RepoRow(item, onClick = { opened = item })
            }
        }
    }
}

@Composable
private fun UserHeader(user: GiteaUser, host: String, repoCount: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(url = user.avatarUrl, name = user.login, size = 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        user.fullName.ifBlank { user.login },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "@${user.login} · $host",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                label = stringResource(R.string.gitea_stat_repos),
                value = repoCount,
                modifier = Modifier.weight(1f),
                accent = ServiceKind.GITEA.color,
            )
            StatTile(stringResource(R.string.gitea_stat_starred), user.starred.toString(), Modifier.weight(1f))
            StatTile(stringResource(R.string.gitea_stat_followers), user.followers.toString(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun RepoRow(repo: GiteaRepo, onClick: () -> Unit) {
    Panel(onClick = onClick) {
        Text(
            repo.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (repo.description.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                repo.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (repo.private || repo.fork || repo.archived || repo.mirror) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (repo.private) Tag(stringResource(R.string.gitea_tag_private))
                if (repo.fork) Tag(stringResource(R.string.gitea_tag_fork))
                if (repo.mirror) Tag(stringResource(R.string.gitea_tag_mirror))
                if (repo.archived) Tag(stringResource(R.string.gitea_tag_archived))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (repo.language.isNotBlank()) {
                StatusLight(ServiceKind.GITEA.color, Modifier.size(8.dp))
                Spacer(Modifier.width(6.dp))
                Text(repo.language, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                Spacer(Modifier.width(14.dp))
            }
            Icon(
                Icons.Default.Star,
                contentDescription = pluralStringResource(R.plurals.gitea_stars, repo.stars, repo.stars),
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
            Text(repo.stars.toString(), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            relativeTime(repo.updatedAt)?.let {
                Text(
                    stringResource(R.string.gitea_updated, it),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
