package com.rackpocket.app.svc.beszel

import android.content.Context
import androidx.compose.runtime.Composable
import com.rackpocket.app.R
import com.rackpocket.app.core.connector.Connector
import com.rackpocket.app.core.model.CredentialField
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Glance
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind

/** Beszel: a monitoring hub that collects CPU, memory, disk and network figures from its agents. */
object BeszelConnector : Connector {
    override val kind = ServiceKind.BESZEL

    override val fields: List<CredentialField> = listOf(
        CredentialField(BeszelApi.KEY_EMAIL, R.string.beszel_field_email),
        CredentialField(BeszelApi.KEY_PASSWORD, R.string.beszel_field_password, secret = true),
    )

    override suspend fun signIn(endpoint: Endpoint, input: Map<String, String>): Map<String, String> {
        val email = input[BeszelApi.KEY_EMAIL].orEmpty().trim()
        val password = input[BeszelApi.KEY_PASSWORD].orEmpty()
        val token = BeszelApi.requestToken(endpoint, email, password)
        // E-mail and password are kept so an expired token can be replaced without asking again.
        return mapOf(
            BeszelApi.KEY_EMAIL to email,
            BeszelApi.KEY_PASSWORD to password,
            BeszelApi.KEY_TOKEN to token,
        )
    }

    override suspend fun glance(profile: Profile, context: Context): Glance {
        val systems = BeszelApi(profile).systems()
        if (systems.isEmpty()) return Glance(context.getString(R.string.beszel_glance_none))
        val up = systems.count { it.status == BeszelStatus.UP }
        val down = systems.filter { it.status == BeszelStatus.DOWN }.map { it.name }
        return Glance(
            headline = context.getString(R.string.beszel_glance_up, up, systems.size),
            detail = if (down.isEmpty()) null else context.getString(R.string.beszel_glance_down, down.joinToString(", ")),
        )
    }

    @Composable
    override fun Screen(profile: Profile, onBack: () -> Unit) {
        BeszelScreen(profile, onBack)
    }
}
