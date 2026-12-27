package com.rackpocket.app.core.connector

import android.content.Context
import androidx.compose.runtime.Composable
import com.rackpocket.app.core.model.CredentialField
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Glance
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.model.ServiceKind

/**
 * Everything RackPocket needs to know about one kind of service.
 * The shell (home, add form, navigation) only talks to this interface.
 */
interface Connector {
    val kind: ServiceKind

    /** What the "add connection" form asks for, besides the address and the label. */
    val fields: List<CredentialField>

    /**
     * Checks [input] (keyed by [CredentialField.key]) against the server and returns the credentials
     * to store with the profile. Throws when the server rejects them or cannot be reached.
     */
    suspend fun signIn(endpoint: Endpoint, input: Map<String, String>): Map<String, String>

    /** A one-line status for the home rack. Throwing marks the profile as unreachable. */
    suspend fun glance(profile: Profile, context: Context): Glance

    /** The service's own screen. It owns any navigation inside itself and calls [onBack] to leave. */
    @Composable
    fun Screen(profile: Profile, onBack: () -> Unit)
}
