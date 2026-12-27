package com.rackpocket.app.svc.beszel

import android.util.Base64
import com.rackpocket.app.Rack
import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.net.ApiClient
import com.rackpocket.app.core.net.ApiException
import com.rackpocket.app.core.net.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/** Talks to one Beszel hub (a PocketBase app) and keeps its session token fresh. */
class BeszelApi(private val profile: Profile) {

    suspend fun systems(): List<BeszelSystem> = authed { client ->
        client.get<BeszelPage<BeszelSystemRecord>>(
            "api/collections/systems/records",
            mapOf("perPage" to "500", "sort" to "name", "skipTotal" to "1"),
        ).items.map { it.toSystem() }
    }

    /** The system itself, its last hour of one-minute samples and its latest container figures. */
    suspend fun detail(id: String): BeszelDetail = coroutineScope {
        val system = "system='${id.replace("'", "\\'")}'"
        // Only the last hour, so a system that stopped reporting does not show old figures as current.
        val since = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(System.currentTimeMillis() - 65 * 60_000L))
        val filter = "($system && type='1m' && created>='$since')"
        val record = async {
            authed { it.get<BeszelSystemRecord>("api/collections/systems/records/$id") }
        }
        val history = async {
            authed { client ->
                client.get<BeszelPage<BeszelStatsRecord>>(
                    "api/collections/system_stats/records",
                    mapOf("filter" to filter, "sort" to "-created", "perPage" to "60", "skipTotal" to "1"),
                ).items
            }
        }
        // Extras: a hub that lacks these collections (or hides them) must not break the screen.
        val containers = async {
            optional {
                authed { client ->
                    client.get<BeszelPage<BeszelStatsRecord>>(
                        "api/collections/container_stats/records",
                        mapOf("filter" to filter, "sort" to "-created", "perPage" to "1", "skipTotal" to "1"),
                    ).items.firstOrNull()?.toContainers()
                }
            } ?: emptyList()
        }
        val row = record.await()
        val needsDetails = (row.info as? JsonObject)?.containsKey("h") != true
        val details = if (needsDetails) {
            optional {
                authed { client ->
                    client.get<BeszelPage<BeszelDetailsRecord>>(
                        "api/collections/system_details/records",
                        mapOf("filter" to "($system)", "perPage" to "1", "skipTotal" to "1"),
                    ).items.firstOrNull()
                }
            }
        } else {
            null
        }
        BeszelDetail(
            system = row.toSystem(details),
            history = history.await().mapNotNull { it.toSample() }.reversed(),
            containers = containers.await(),
        )
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    // -----------------------------------------------------------------------------------------
    // Session handling
    // -----------------------------------------------------------------------------------------

    private val canSignIn: Boolean
        get() = !profile.credentials[KEY_EMAIL].isNullOrBlank() && !profile.credentials[KEY_PASSWORD].isNullOrEmpty()

    private fun currentToken(): String = tokens[profile.id] ?: profile.credentials[KEY_TOKEN].orEmpty()

    private fun client(token: String) = ApiClient(profile.endpoint, mapOf("Authorization" to token))

    /**
     * Runs [block] with a valid token. PocketBase quietly treats an expired token as "not signed in"
     * (lists just come back empty), so the expiry is checked up front; a 401 is still handled by
     * signing in again once and retrying.
     */
    private suspend fun <T> authed(block: suspend (ApiClient) -> T): T {
        var token = currentToken()
        if ((token.isBlank() || isExpired(token)) && canSignIn) token = renew(token)
        return try {
            block(client(token))
        } catch (e: ApiException) {
            if (e.status != 401 || !canSignIn) throw e
            block(client(renew(token)))
        }
    }

    /** Signs in again unless another request already replaced [stale] while this one waited. */
    private suspend fun renew(stale: String): String = lockFor(profile.id).withLock {
        val now = currentToken()
        if (now.isNotBlank() && now != stale && !isExpired(now)) return@withLock now
        val fresh = requestToken(
            profile.endpoint,
            profile.credentials[KEY_EMAIL].orEmpty(),
            profile.credentials[KEY_PASSWORD].orEmpty(),
        )
        tokens[profile.id] = fresh
        val stored = Rack.profiles.find(profile.id)?.credentials ?: profile.credentials
        Rack.profiles.setCredentials(profile.id, stored + (KEY_TOKEN to fresh))
        fresh
    }

    companion object {
        const val KEY_EMAIL = "email"
        const val KEY_PASSWORD = "password"
        const val KEY_TOKEN = "token"

        /** Newest token per profile id; the [Profile] a screen holds may be older than the store. */
        private val tokens = ConcurrentHashMap<String, String>()
        private val locks = ConcurrentHashMap<String, Mutex>()

        private fun lockFor(id: String): Mutex = locks.getOrPut(id) { Mutex() }

        /** Exchanges e-mail and password for a session token. */
        suspend fun requestToken(endpoint: Endpoint, email: String, password: String): String {
            val body = buildJsonObject {
                put("identity", email)
                put("password", password)
            }.toString()
            val answer = try {
                ApiClient(endpoint).send<BeszelAuthAnswer>("POST", "api/collections/users/auth-with-password", body)
            } catch (e: ApiException) {
                // PocketBase answers 400 to a wrong e-mail or password; report it as refused credentials.
                throw if (e.status == 400) ApiException(401, "") else e
            }
            if (answer.token.isBlank()) throw ApiException(401, "")
            return answer.token
        }

        /** Reads the `exp` claim of the JWT. An unreadable token counts as still valid. */
        private fun isExpired(token: String): Boolean = try {
            val payload = token.split('.').getOrNull(1) ?: return false
            val text = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
            val exp = Net.json.parseToJsonElement(text).let { it as? JsonObject }?.get("exp")?.jsonPrimitive?.longOrNull
            exp != null && exp - 60 < System.currentTimeMillis() / 1000
        } catch (e: Exception) {
            false
        }
    }
}
