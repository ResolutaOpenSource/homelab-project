package com.rackpocket.app.svc.gitea

import android.content.Context
import androidx.compose.runtime.Composable
import com.rackpocket.app.R
import com.rackpocket.app.core.connector.Connector
import com.rackpocket.app.core.model.CredentialField
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Glance
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind

/** Gitea and Forgejo: browse repositories, files, commits, issues and pull requests (read-only). */
object GiteaConnector : Connector {
    override val kind = ServiceKind.GITEA

    override val fields: List<CredentialField> = listOf(
        CredentialField(key = GiteaApi.KEY_TOKEN, label = R.string.gitea_field_token, secret = true),
    )

    override suspend fun signIn(endpoint: Endpoint, input: Map<String, String>): Map<String, String> {
        val token = input[GiteaApi.KEY_TOKEN].orEmpty().trim()
        val user = GiteaApi(endpoint, token).me()
        return mapOf(GiteaApi.KEY_TOKEN to token, GiteaApi.KEY_LOGIN to user.login)
    }

    override suspend fun glance(profile: Profile, context: Context): Glance {
        val api = GiteaApi(profile)
        val first = api.myRepos(page = 1, limit = GLANCE_LIMIT)
        // The total is only sent in a header, so probe for one item right after the first page instead.
        val more = first.isNotEmpty() && runCatching { api.myRepos(page = first.size + 1, limit = 1) }
            .getOrDefault(emptyList()).any { probe -> first.none { it.id == probe.id } }
        val headline = if (more) {
            context.getString(R.string.gitea_glance_repos_more, first.size)
        } else {
            context.resources.getQuantityString(R.plurals.gitea_glance_repos, first.size, first.size)
        }
        val login = profile.credentials[GiteaApi.KEY_LOGIN].orEmpty()
        return Glance(headline, login.takeIf { it.isNotBlank() }?.let { context.getString(R.string.gitea_glance_user, it) })
    }

    @Composable
    override fun Screen(profile: Profile, onBack: () -> Unit) = GiteaScreen(profile, onBack)

    private const val GLANCE_LIMIT = 50
}
