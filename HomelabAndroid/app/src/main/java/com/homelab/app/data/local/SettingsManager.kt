package com.homelab.app.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.homelab.app.domain.model.ServiceConnection
import com.homelab.app.util.ServiceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsManager @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val json: Json
) {
    private object Keys {
        val INTERNAL_SSID = stringPreferencesKey("internal_ssid")
        val USE_BIOMETRICS = booleanPreferencesKey("use_biometrics")
        
        val PORTAINER_INSTANCES = stringPreferencesKey("portainer_instances")

        fun connectionKey(type: ServiceType) = stringPreferencesKey("connection_${type.name.lowercase()}")
    }

    val internalSsid: Flow<String?> = dataStore.data.map { it[Keys.INTERNAL_SSID] }
    val useBiometrics: Flow<Boolean> = dataStore.data.map { it[Keys.USE_BIOMETRICS] ?: false }

    val allConnections: Flow<Map<ServiceType, ServiceConnection?>> = dataStore.data.map { prefs ->
        ServiceType.entries.filter { it != ServiceType.UNKNOWN }.associateWith { type ->
            prefs[Keys.connectionKey(type)]?.let { jsonString ->
                try {
                    json.decodeFromString<ServiceConnection>(jsonString)
                } catch (e: Exception) {
                    android.util.Log.e("SettingsManager", "Error decoding connection for $type: ${e.message}")
                    null
                }
            }
        }
    }

    fun getConnection(type: ServiceType): Flow<ServiceConnection?> = dataStore.data.map { prefs ->
        prefs[Keys.connectionKey(type)]?.let { jsonString ->
            try {
                json.decodeFromString<ServiceConnection>(jsonString)
            } catch (e: Exception) {
                android.util.Log.e("SettingsManager", "Error decoding connection for $type: ${e.message}")
                null
            }
        }
    }

    suspend fun saveConnection(connection: ServiceConnection) {
        val type = connection.type
        val jsonString = json.encodeToString(connection)
        dataStore.edit { prefs ->
            if (type == ServiceType.PORTAINER) {
                // Keep the saved-instances list in sync with the active connection
                val instances = readPortainerInstances(prefs)
                writePortainerInstances(prefs, upsert(instances, connection))
            }
            prefs[Keys.connectionKey(type)] = jsonString
        }
    }

    suspend fun deleteConnection(type: ServiceType) {
        dataStore.edit { prefs ->
            if (type == ServiceType.PORTAINER) {
                // Only the active instance is removed; the next saved one (if any) becomes active
                val activeId = decodeConnection(prefs[Keys.connectionKey(type)])?.instanceId
                removePortainerInstanceInternal(prefs, activeId)
            } else {
                prefs.remove(Keys.connectionKey(type))
            }
        }
    }

    // --- Portainer: multiple instances ---
    // `connection_portainer` always holds the ACTIVE instance (read by interceptors/repositories).
    // `portainer_instances` holds every saved instance, the active one included.

    val portainerInstances: Flow<List<ServiceConnection>> = dataStore.data.map { prefs ->
        readPortainerInstances(prefs)
    }

    suspend fun addPortainerInstance(connection: ServiceConnection) {
        dataStore.edit { prefs ->
            val instances = readPortainerInstances(prefs)
            writePortainerInstances(prefs, upsert(instances, connection))
            prefs[Keys.connectionKey(ServiceType.PORTAINER)] = json.encodeToString(connection)
        }
    }

    suspend fun switchPortainerInstance(instanceId: String) {
        dataStore.edit { prefs ->
            val instances = readPortainerInstances(prefs)
            val target = instances.firstOrNull { it.instanceId == instanceId } ?: return@edit
            writePortainerInstances(prefs, instances)
            prefs[Keys.connectionKey(ServiceType.PORTAINER)] = json.encodeToString(target)
        }
    }

    /** Sets (or clears, when blank) the fallback URL of any saved instance, active or not. */
    suspend fun updatePortainerInstanceFallback(instanceId: String, fallbackUrl: String?) {
        dataStore.edit { prefs ->
            val instances = readPortainerInstances(prefs)
            val target = instances.firstOrNull { it.instanceId == instanceId } ?: return@edit
            val updated = target.copy(fallbackUrl = fallbackUrl?.takeIf { it.isNotBlank() })
            writePortainerInstances(prefs, upsert(instances, updated))
            val activeKey = Keys.connectionKey(ServiceType.PORTAINER)
            if (decodeConnection(prefs[activeKey])?.instanceId == instanceId) {
                prefs[activeKey] = json.encodeToString(updated)
            }
        }
    }

    suspend fun removePortainerInstance(instanceId: String) {
        dataStore.edit { prefs ->
            removePortainerInstanceInternal(prefs, instanceId)
        }
    }

    private fun removePortainerInstanceInternal(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        instanceId: String?
    ) {
        val activeKey = Keys.connectionKey(ServiceType.PORTAINER)
        val activeId = decodeConnection(prefs[activeKey])?.instanceId
        val remaining = readPortainerInstances(prefs).filter { it.instanceId != instanceId }
        writePortainerInstances(prefs, remaining)
        if (instanceId == activeId || activeId == null) {
            val next = remaining.firstOrNull()
            if (next != null) {
                prefs[activeKey] = json.encodeToString(next)
            } else {
                prefs.remove(activeKey)
            }
        }
    }

    private fun decodeConnection(jsonString: String?): ServiceConnection? {
        if (jsonString == null) return null
        return try {
            json.decodeFromString<ServiceConnection>(jsonString)
        } catch (e: Exception) {
            android.util.Log.e("SettingsManager", "Error decoding connection: ${e.message}")
            null
        }
    }

    /** Saved instances; migrates pre-multi-instance installs by seeding the list with the active connection. */
    private fun readPortainerInstances(prefs: Preferences): List<ServiceConnection> {
        val stored = prefs[Keys.PORTAINER_INSTANCES]?.let { jsonString ->
            try {
                json.decodeFromString<List<ServiceConnection>>(jsonString)
            } catch (e: Exception) {
                android.util.Log.e("SettingsManager", "Error decoding Portainer instances: ${e.message}")
                null
            }
        }.orEmpty()

        val active = decodeConnection(prefs[Keys.connectionKey(ServiceType.PORTAINER)]) ?: return stored
        return if (stored.none { it.instanceId == active.instanceId }) stored + active else stored
    }

    private fun writePortainerInstances(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        instances: List<ServiceConnection>
    ) {
        if (instances.isEmpty()) {
            prefs.remove(Keys.PORTAINER_INSTANCES)
        } else {
            prefs[Keys.PORTAINER_INSTANCES] = json.encodeToString(instances)
        }
    }

    private fun upsert(instances: List<ServiceConnection>, connection: ServiceConnection): List<ServiceConnection> {
        return if (instances.any { it.instanceId == connection.instanceId }) {
            instances.map { if (it.instanceId == connection.instanceId) connection else it }
        } else {
            instances + connection
        }
    }

    suspend fun setInternalSsid(ssid: String) {
        dataStore.edit { it[Keys.INTERNAL_SSID] = ssid }
    }

    suspend fun setUseBiometrics(use: Boolean) {
        dataStore.edit { it[Keys.USE_BIOMETRICS] = use }
    }
}
