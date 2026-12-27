package com.rackpocket.app.svc.jellyfin

import android.content.Context
import androidx.compose.runtime.Composable
import com.rackpocket.app.R
import com.rackpocket.app.core.connector.Connector
import com.rackpocket.app.core.model.CredentialField
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Glance
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.text.NumberFormat
import java.util.UUID

/** Jellyfin media server: who is watching, what the libraries hold, and a read-only catalogue browser. */
object JellyfinConnector : Connector {
    override val kind = ServiceKind.JELLYFIN

    override val fields: List<CredentialField> = listOf(
        CredentialField(JellyfinApi.KEY_USERNAME, R.string.jellyfin_field_username),
        CredentialField(JellyfinApi.KEY_PASSWORD, R.string.jellyfin_field_password, secret = true, optional = true),
    )

    override suspend fun signIn(endpoint: Endpoint, input: Map<String, String>): Map<String, String> {
        val username = input[JellyfinApi.KEY_USERNAME].orEmpty().trim()
        val password = input[JellyfinApi.KEY_PASSWORD].orEmpty()
        // The server ties the access token to this id, so it is created once and kept with the profile.
        val deviceId = UUID.randomUUID().toString()
        val result = JellyfinApi.authenticate(endpoint, deviceId, username, password)
        if (result.accessToken.isEmpty() || result.user.id.isEmpty()) {
            throw IOException("The server did not return a session")
        }
        // The password is deliberately not kept.
        return mapOf(
            JellyfinApi.KEY_TOKEN to result.accessToken,
            JellyfinApi.KEY_USER_ID to result.user.id,
            JellyfinApi.KEY_USER_NAME to result.user.name.ifBlank { username },
            JellyfinApi.KEY_DEVICE_ID to deviceId,
            JellyfinApi.KEY_ADMIN to result.user.policy.isAdministrator.toString(),
        )
    }

    override suspend fun glance(profile: Profile, context: Context): Glance {
        val api = JellyfinApi(profile)
        // Counts double as the reachability check: when they fail, the profile shows as unreachable.
        val counts = api.counts()
        val watching = try {
            api.nowPlayingOrNull()?.size
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        val res = context.resources
        val number = NumberFormat.getIntegerInstance()
        val totals = buildList {
            if (counts.movies > 0) add(res.getQuantityString(R.plurals.jellyfin_count_movies, counts.movies, number.format(counts.movies)))
            if (counts.series > 0) add(res.getQuantityString(R.plurals.jellyfin_count_series, counts.series, number.format(counts.series)))
            if (isEmpty() && counts.albums > 0) add(res.getQuantityString(R.plurals.jellyfin_count_albums, counts.albums, number.format(counts.albums)))
            if (isEmpty() && counts.songs > 0) add(res.getQuantityString(R.plurals.jellyfin_count_songs, counts.songs, number.format(counts.songs)))
        }

        return if (watching != null) {
            val headline = if (watching == 0) {
                context.getString(R.string.jellyfin_glance_idle)
            } else {
                res.getQuantityString(R.plurals.jellyfin_glance_watching, watching, watching)
            }
            Glance(headline, totals.joinToString(" · ").ifEmpty { null })
        } else if (totals.isEmpty()) {
            Glance(context.getString(R.string.jellyfin_glance_empty))
        } else {
            Glance(totals.first(), totals.drop(1).joinToString(" · ").ifEmpty { null })
        }
    }

    @Composable
    override fun Screen(profile: Profile, onBack: () -> Unit) {
        JellyfinScreen(profile, onBack)
    }
}
