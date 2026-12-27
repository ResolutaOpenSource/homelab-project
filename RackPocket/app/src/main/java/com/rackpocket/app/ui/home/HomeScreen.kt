package com.rackpocket.app.ui.home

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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rackpocket.app.R
import com.rackpocket.app.Rack
import com.rackpocket.app.core.connector.Connectors
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.ui.kit.ConfirmDialog
import com.rackpocket.app.ui.kit.Led
import com.rackpocket.app.ui.kit.Load
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.StatusLight
import com.rackpocket.app.ui.kit.color
import com.rackpocket.app.ui.kit.rememberLoad
import com.rackpocket.app.ui.kit.userMessage
import kotlinx.coroutines.launch

/** The rack: every saved connection as one unit with a status light and a one-line summary. */
@Composable
fun HomeScreen(onOpen: (Profile) -> Unit, onAdd: () -> Unit, onSettings: () -> Unit) {
    val profiles by Rack.profiles.profiles.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }

    RackScaffold(
        title = stringResource(R.string.app_name),
        subtitle = if (profiles.isEmpty()) null else stringResource(R.string.home_units, profiles.size),
        actions = {
            IconButton(onClick = { refresh++ }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.home_add)) },
            )
        },
    ) { padding ->
        if (profiles.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_empty_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(profiles, key = { it.id }) { profile ->
                    RackUnit(profile = profile, refresh = refresh, onOpen = { onOpen(profile) })
                }
            }
        }
    }
}

@Composable
private fun RackUnit(profile: Profile, refresh: Int, onOpen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glance = rememberLoad(profile, refresh) { Connectors.of(profile.kind).glance(profile, context) }
    var menuOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }

    val state = glance.state
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(profile.kind.color))
            Column(Modifier.weight(1f).padding(start = 14.dp, top = 14.dp, bottom = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusLight(
                        when (state) {
                            is Load.Ready -> Led.ok
                            is Load.Failed -> Led.bad
                            Load.Busy -> Led.warn
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        profile.kind.title.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = profile.kind.color,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    profile.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when (state) {
                        is Load.Ready -> listOfNotNull(state.value.headline, state.value.detail).joinToString(" · ")
                        is Load.Failed -> state.error.userMessage(context)
                        Load.Busy -> stringResource(R.string.home_checking)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state is Load.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit)) },
                        onClick = { menuOpen = false; editing = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; removing = true },
                    )
                }
            }
        }
    }

    if (editing) {
        EditProfileDialog(
            profile = profile,
            onDismiss = { editing = false },
            onSave = { label, alternate ->
                editing = false
                scope.launch {
                    Rack.profiles.rename(profile.id, label)
                    Rack.profiles.setAlternate(profile.id, alternate)
                }
            },
        )
    }
    if (removing) {
        ConfirmDialog(
            title = stringResource(R.string.remove_title, profile.displayName),
            text = stringResource(R.string.remove_text),
            confirmLabel = stringResource(R.string.remove),
            onConfirm = {
                removing = false
                scope.launch { Rack.profiles.remove(profile.id) }
            },
            onDismiss = { removing = false },
        )
    }
}

@Composable
private fun EditProfileDialog(profile: Profile, onDismiss: () -> Unit, onSave: (label: String, alternate: String) -> Unit) {
    var label by remember { mutableStateOf(profile.label) }
    var alternate by remember { mutableStateOf(profile.endpoint.alternate.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(profile.kind.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(profile.endpoint.primary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.field_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = alternate,
                    onValueChange = { alternate = it },
                    label = { Text(stringResource(R.string.field_alternate)) },
                    supportingText = { Text(stringResource(R.string.field_alternate_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { Button(onClick = { onSave(label, alternate) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
