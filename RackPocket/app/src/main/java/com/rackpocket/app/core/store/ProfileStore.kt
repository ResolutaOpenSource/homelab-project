package com.rackpocket.app.core.store

import android.content.Context
import android.util.Log
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Saved connections, kept in one encrypted file. */
class ProfileStore(context: Context) {
    private val file = File(context.filesDir, "profiles.bin")
    private val box = SecureBox("rackpocket.profiles")
    private val lock = Mutex()
    private val serializer = ListSerializer(Profile.serializer())

    private val _profiles = MutableStateFlow(read())
    val profiles: StateFlow<List<Profile>> = _profiles

    fun find(id: String): Profile? = _profiles.value.firstOrNull { it.id == id }

    suspend fun save(profile: Profile) = change { list ->
        if (list.any { it.id == profile.id }) list.map { if (it.id == profile.id) profile else it } else list + profile
    }

    suspend fun remove(id: String) = change { list -> list.filterNot { it.id == id } }

    suspend fun rename(id: String, label: String) = edit(id) { it.copy(label = label.trim()) }

    suspend fun setAlternate(id: String, alternate: String?) =
        edit(id) { it.copy(endpoint = it.endpoint.copy(alternate = Endpoint.tidy(alternate))) }

    /** Connectors call this when the server hands out a fresh session or token. */
    suspend fun setCredentials(id: String, credentials: Map<String, String>) =
        edit(id) { it.copy(credentials = credentials) }

    private suspend fun edit(id: String, transform: (Profile) -> Profile) =
        change { list -> list.map { if (it.id == id) transform(it) else it } }

    private suspend fun change(transform: (List<Profile>) -> List<Profile>) = lock.withLock {
        val next = transform(_profiles.value)
        withContext(Dispatchers.IO) {
            val bytes = Net.json.encodeToString(serializer, next).toByteArray()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(box.seal(bytes))
            if (!tmp.renameTo(file)) {
                file.writeBytes(tmp.readBytes())
                tmp.delete()
            }
        }
        _profiles.value = next
    }

    private fun read(): List<Profile> {
        if (!file.exists()) return emptyList()
        return try {
            Net.json.decodeFromString(serializer, String(box.open(file.readBytes())))
        } catch (e: Exception) {
            Log.e("ProfileStore", "Saved connections could not be read", e)
            emptyList()
        }
    }
}
