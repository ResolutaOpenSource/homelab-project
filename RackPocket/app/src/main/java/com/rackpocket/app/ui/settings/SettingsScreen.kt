package com.rackpocket.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rackpocket.app.Links
import com.rackpocket.app.R
import com.rackpocket.app.Rack
import com.rackpocket.app.core.store.LanguageChoice
import com.rackpocket.app.core.store.ThemeChoice
import com.rackpocket.app.ui.kit.InfoRow
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.SectionTitle

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val theme by Rack.prefs.theme.collectAsStateWithLifecycle()
    val language by Rack.prefs.language.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    RackScaffold(title = stringResource(R.string.settings), onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle(stringResource(R.string.settings_theme))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeChoice.entries.forEach { choice ->
                    FilterChip(
                        selected = theme == choice,
                        onClick = { Rack.prefs.setTheme(choice) },
                        label = {
                            Text(
                                stringResource(
                                    when (choice) {
                                        ThemeChoice.SYSTEM -> R.string.settings_follow_system
                                        ThemeChoice.LIGHT -> R.string.settings_theme_light
                                        ThemeChoice.DARK -> R.string.settings_theme_dark
                                    }
                                )
                            )
                        },
                    )
                }
            }

            SectionTitle(stringResource(R.string.settings_language))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LanguageChoice.entries.forEach { choice ->
                    FilterChip(
                        selected = language == choice,
                        onClick = { Rack.prefs.setLanguage(choice) },
                        label = {
                            Text(
                                when (choice) {
                                    LanguageChoice.SYSTEM -> stringResource(R.string.settings_follow_system)
                                    LanguageChoice.ENGLISH -> "English"
                                    LanguageChoice.PORTUGUESE_BR -> "Português (Brasil)"
                                }
                            )
                        },
                    )
                }
            }

            SectionTitle(stringResource(R.string.settings_about))
            Panel {
                InfoRow(stringResource(R.string.settings_version), version)
            }
            Panel(onClick = { uriHandler.openUri(Links.SOURCE) }) {
                Text(stringResource(R.string.settings_source), fontWeight = FontWeight.SemiBold)
                Text(Links.SOURCE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (Links.SUPPORT.isNotBlank()) {
                Panel(onClick = { uriHandler.openUri(Links.SUPPORT) }) {
                    Text(stringResource(R.string.settings_support), fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.settings_support_text),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
