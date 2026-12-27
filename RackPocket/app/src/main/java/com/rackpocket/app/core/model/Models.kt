package com.rackpocket.app.core.model

import androidx.annotation.StringRes
import kotlinx.serialization.Serializable

/** The self-hosted services RackPocket can talk to. */
@Serializable
enum class ServiceKind(val title: String, val accent: Long) {
    PORTAINER("Portainer", 0xFF2D9CDB),
    PIHOLE("Pi-hole", 0xFFE5484D),
    BESZEL("Beszel", 0xFF8E6CEF),
    GITEA("Gitea", 0xFF5FA83A),
    JELLYFIN("Jellyfin", 0xFFAA5CC3),
}

/** Where a service lives: a main address and an optional second one tried when the first is unreachable. */
@Serializable
data class Endpoint(val primary: String, val alternate: String? = null) {
    val host: String
        get() = primary.substringAfter("://").substringBefore('/')

    companion object {
        /** Adds a scheme when missing and drops trailing slashes. Blank input gives null. */
        fun tidy(raw: String?): String? {
            val t = raw?.trim().orEmpty()
            if (t.isEmpty()) return null
            val withScheme = if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t"
            return withScheme.trimEnd('/')
        }
    }
}

/**
 * One saved connection. Any number of profiles of the same kind may exist.
 * [credentials] holds whatever the kind's connector decided to keep (tokens, keys, user ids).
 */
@Serializable
data class Profile(
    val id: String,
    val kind: ServiceKind,
    val label: String,
    val endpoint: Endpoint,
    val credentials: Map<String, String> = emptyMap(),
) {
    val displayName: String get() = label.ifBlank { endpoint.host }
}

/** A field the "add connection" form asks for. */
data class CredentialField(
    val key: String,
    @StringRes val label: Int,
    val secret: Boolean = false,
    val optional: Boolean = false,
)

/** Short summary shown on the home rack for a profile. */
data class Glance(val headline: String, val detail: String? = null)
