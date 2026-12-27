package com.homelab.app.domain.model

import com.homelab.app.util.ServiceType
import kotlinx.serialization.Serializable

@Serializable
data class ServiceConnection(
    val type: ServiceType,
    val url: String, // Primary URL (usually Internal IP)
    val token: String = "",
    val username: String? = null,
    val apiKey: String? = null,
    val fallbackUrl: String? = null, // Secondary URL (usually External/Cloudlare)
    val instanceId: String = "default", // Distinguishes multiple saved instances of the same service
    val name: String? = null // Optional user-facing label
) {
    val id: String get() = type.name

    /** Label shown in the UI: custom name if set, otherwise the URL host. */
    val displayLabel: String
        get() {
            if (!name.isNullOrBlank()) return name
            val host = url.substringAfter("://").substringBefore("/").trim()
            return host.ifBlank { url }
        }
}
