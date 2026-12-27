package com.rackpocket.app.svc.portainer

import android.content.Context
import androidx.compose.runtime.Composable
import com.rackpocket.app.R
import com.rackpocket.app.core.connector.Connector
import com.rackpocket.app.core.model.CredentialField
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Glance
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind

/** Portainer: container management through its HTTP API, signed in with an API access token. */
object PortainerConnector : Connector {
    override val kind = ServiceKind.PORTAINER

    override val fields: List<CredentialField> = listOf(
        CredentialField(key = PortainerApi.TOKEN, label = R.string.portainer_field_token, secret = true),
    )

    override suspend fun signIn(endpoint: Endpoint, input: Map<String, String>): Map<String, String> {
        val token = input[PortainerApi.TOKEN].orEmpty().trim()
        // Asking for one environment is cheap and fails with 401 when the token is wrong.
        PortainerApi(endpoint, token).probe()
        return mapOf(PortainerApi.TOKEN to token)
    }

    override suspend fun glance(profile: Profile, context: Context): Glance {
        val environments = PortainerApi(profile).environments()
        val running = environments.sumOf { it.snapshot?.running ?: 0 }
        val total = environments.sumOf { it.snapshot?.total ?: 0 }
        val res = context.resources
        return Glance(
            headline = context.getString(R.string.portainer_glance_running, running),
            detail = res.getQuantityString(R.plurals.portainer_glance_containers, total, total) + " · " +
                res.getQuantityString(R.plurals.portainer_glance_environments, environments.size, environments.size),
        )
    }

    @Composable
    override fun Screen(profile: Profile, onBack: () -> Unit) = PortainerScreen(profile, onBack)
}
