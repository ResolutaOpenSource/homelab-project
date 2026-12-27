package com.rackpocket.app.svc.pihole

import android.content.Context
import androidx.compose.runtime.Composable
import com.rackpocket.app.R
import com.rackpocket.app.core.connector.Connector
import com.rackpocket.app.core.model.CredentialField
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Glance
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind
import com.rackpocket.app.ui.kit.formatPercent

/** Pi-hole: DNS blocking status, a switch for it and the day's statistics. */
object PiholeConnector : Connector {
    override val kind = ServiceKind.PIHOLE

    /** One secret: the web password or an app password (v6), or the API token (v5). A v6 server may have none. */
    override val fields: List<CredentialField> = listOf(
        CredentialField(PiholeApi.KEY_SECRET, R.string.pihole_field_secret, secret = true, optional = true),
    )

    override suspend fun signIn(endpoint: Endpoint, input: Map<String, String>): Map<String, String> =
        PiholeApi.signIn(endpoint, input[PiholeApi.KEY_SECRET].orEmpty())

    override suspend fun glance(profile: Profile, context: Context): Glance {
        val data = PiholeApi.loadBrief(profile)
        val detail = context.getString(R.string.pihole_glance_queries, formatCount(data.summary.queries))
        return if (data.blocking == Blocking.OFF) {
            Glance(context.getString(R.string.pihole_glance_off), detail)
        } else {
            Glance(context.getString(R.string.pihole_glance_blocked, formatPercent(data.summary.percentBlocked)), detail)
        }
    }

    @Composable
    override fun Screen(profile: Profile, onBack: () -> Unit) {
        PiholeScreen(profile, onBack)
    }
}
