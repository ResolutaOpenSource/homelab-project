package com.rackpocket.app.ui.add

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.rackpocket.app.R
import com.rackpocket.app.Rack
import com.rackpocket.app.core.connector.Connector
import com.rackpocket.app.core.connector.Connectors
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.ui.kit.Panel
import com.rackpocket.app.ui.kit.RackScaffold
import com.rackpocket.app.ui.kit.StatusLight
import com.rackpocket.app.ui.kit.color
import com.rackpocket.app.ui.kit.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

/** Step 1: which service is being added. */
@Composable
fun PickKindScreen(onBack: () -> Unit, onPick: (ServiceKind) -> Unit) {
    RackScaffold(title = stringResource(R.string.add_title), onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Connectors.all.forEach { connector ->
                Panel(onClick = { onPick(connector.kind) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusLight(connector.kind.color, Modifier.size(12.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            connector.kind.title,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                }
            }
        }
    }
}

/** Step 2: address and credentials, checked against the server before anything is saved. */
@Composable
fun AddProfileScreen(connector: Connector, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var alternate by remember { mutableStateOf("") }
    val input = remember { mutableStateMapOf<String, String>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val primary = Endpoint.tidy(address)
        val missing = connector.fields.any { !it.optional && input[it.key].isNullOrBlank() }
        if (primary == null || missing) {
            error = context.getString(R.string.add_missing)
            return
        }
        val endpoint = Endpoint(primary, Endpoint.tidy(alternate))
        busy = true
        error = null
        scope.launch {
            try {
                val credentials = connector.signIn(endpoint, input.mapValues { it.value.trim() })
                Rack.profiles.save(
                    Profile(
                        id = UUID.randomUUID().toString(),
                        kind = connector.kind,
                        label = label.trim(),
                        endpoint = endpoint,
                        credentials = credentials,
                    )
                )
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage(context)
            } finally {
                busy = false
            }
        }
    }

    RackScaffold(title = connector.kind.title, subtitle = stringResource(R.string.add_subtitle), onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text(stringResource(R.string.field_address)) },
                placeholder = { Text("https://…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            connector.fields.forEach { field ->
                OutlinedTextField(
                    value = input[field.key].orEmpty(),
                    onValueChange = { input[field.key] = it },
                    label = {
                        val name = stringResource(field.label)
                        Text(if (field.optional) stringResource(R.string.field_optional, name) else name)
                    },
                    singleLine = true,
                    visualTransformation = if (field.secret) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = if (field.secret) KeyboardType.Password else KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.field_optional, stringResource(R.string.field_label))) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = alternate,
                onValueChange = { alternate = it },
                label = { Text(stringResource(R.string.field_optional, stringResource(R.string.field_alternate))) },
                supportingText = { Text(stringResource(R.string.field_alternate_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(4.dp))
            Button(onClick = ::submit, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(stringResource(R.string.add_connect))
                }
            }
        }
    }
}
