package com.rackpocket.app.svc.pihole

import android.os.SystemClock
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Whether the server is filtering DNS queries right now. */
internal enum class Blocking { ON, OFF, UNKNOWN }

internal data class PiholeSummary(
    val queries: Long = 0,
    val blocked: Long = 0,
    val percentBlocked: Double = 0.0,
    val gravityDomains: Long = 0,
    val activeClients: Long = 0,
)

/** One line of a "top …" list. [detail] is a second, quieter text (a client's address). */
internal data class Ranked(val label: String, val count: Long, val detail: String? = null)

/** Everything the screen shows. Lists are null when the server could not provide them. */
internal data class PiholeData(
    val version: Int,
    val blocking: Blocking,
    /** Clock time ([SystemClock.elapsedRealtime]) at which a temporary pause ends, when known. */
    val resumesAt: Long? = null,
    val summary: PiholeSummary = PiholeSummary(),
    val topPermitted: List<Ranked>? = null,
    val topBlocked: List<Ranked>? = null,
    val topClients: List<Ranked>? = null,
    val loadedAt: Long = SystemClock.elapsedRealtime(),
)

/**
 * Talks to Pi-hole. Version 6 has a REST API under /api with short-lived sessions;
 * version 5 has /admin/api.php with a fixed token passed as a query parameter.
 */
internal object PiholeApi {
    const val KEY_SECRET = "secret"
    const val KEY_VERSION = "ver"
    const val KEY_SID = "sid"

    private const val TOP_COUNT = 10

    /** Serialises sign-ins so that parallel calls hitting an expired session only open one new session. */
    private val renewLock = Mutex()

    // -----------------------------------------------------------------------------------------
    // Sign-in
    // -----------------------------------------------------------------------------------------

    /** Finds out which API the server speaks, checks the secret and returns the credentials to keep. */
    suspend fun signIn(endpoint: Endpoint, secret: String): Map<String, String> {
        try {
            val sid = if (secret.isEmpty()) {
                // A server without password reports a valid session to anybody.
                val session = parse(ApiClient(endpoint).text("GET", "api/auth")).field("session")
                if (session.field("valid").bool() != true) throw ApiException(401, "")
                ""
            } else {
                openSession(endpoint, secret)
            }
            return mapOf(KEY_VERSION to "6", KEY_SECRET to secret, KEY_SID to sid)
        } catch (e: ApiException) {
            // No /api/auth: this is a version 5 server (or not a Pi-hole at all, which the probe below tells).
            if (e.status != 404 && e.status != 405) throw e
        }

        val token = secret.trim()
        val client = ApiClient(endpoint)
        val auth = authQuery(token)
        val summary = parse(client.text("GET", "admin/api.php?summaryRaw", auth))
        if (summary !is JsonObject || ("status" !in summary && "domains_being_blocked" !in summary)) {
            // Version 5 answers "[]" when the token is missing or wrong.
            throw ApiException(401, "")
        }
        if (token.isNotEmpty()) {
            // The summary may be public; the top lists never are, so they prove the token.
            if (parse(client.text("GET", "admin/api.php?topItems=1", auth)) !is JsonObject) throw ApiException(401, "")
        }
        return mapOf(KEY_VERSION to "5", KEY_SECRET to token)
    }

    /** POST /api/auth. Returns the session id, or "" when the server needs none. */
    private suspend fun openSession(endpoint: Endpoint, secret: String): String {
        val body = buildJsonObject { put("password", secret) }.toString()
        val session = parse(ApiClient(endpoint).text("POST", "api/auth", body = body)).field("session")
        val sid = session.field("sid").string().orEmpty()
        if (session.field("valid").bool() != true) throw ApiException(401, "")
        return sid
    }

    // -----------------------------------------------------------------------------------------
    // Reading
    // -----------------------------------------------------------------------------------------

    /** Only what the home rack needs: one or two requests. */
    suspend fun loadBrief(profile: Profile): PiholeData =
        if (isV5(profile)) v5Summary(profile) else v6Brief(profile)

    suspend fun load(profile: Profile): PiholeData = coroutineScope {
        if (isV5(profile)) {
            val base = v5Summary(profile)
            val items = async { optional { v5(profile, "admin/api.php?topItems=$TOP_COUNT") as? JsonObject } }
            val sources = async { optional { v5(profile, "admin/api.php?getQuerySources=$TOP_COUNT") as? JsonObject } }
            base.copy(
                topPermitted = items.await()?.get("top_queries")?.let(::countMap),
                topBlocked = items.await()?.get("top_ads")?.let(::countMap),
                topClients = sources.await()?.get("top_sources")?.let(::countMap)?.map(::splitClient),
            )
        } else {
            // The first call also renews an expired session, so the parallel ones below find it ready.
            val base = v6Brief(profile)
            val count = TOP_COUNT.toString()
            val permitted = async {
                optional { v6(profile) { it.text("GET", "api/stats/top_domains", mapOf("blocked" to "false", "count" to count)) } }
            }
            val blocked = async {
                optional { v6(profile) { it.text("GET", "api/stats/top_domains", mapOf("blocked" to "true", "count" to count)) } }
            }
            val clients = async {
                optional { v6(profile) { it.text("GET", "api/stats/top_clients", mapOf("count" to count)) } }
            }
            base.copy(
                topPermitted = permitted.await()?.let { v6Domains(parse(it)) },
                topBlocked = blocked.await()?.let { v6Domains(parse(it)) },
                topClients = clients.await()?.let { v6Clients(parse(it)) },
            )
        }
    }

    private suspend fun v6Brief(profile: Profile): PiholeData {
        val state = parse(v6(profile) { it.text("GET", "api/dns/blocking") })
        val stats = parse(v6(profile) { it.text("GET", "api/stats/summary") })
        val queries = stats.field("queries")
        val (blocking, resumesAt) = v6Blocking(state)
        return PiholeData(
            version = 6,
            blocking = blocking,
            resumesAt = resumesAt,
            summary = PiholeSummary(
                queries = queries.field("total").long() ?: 0,
                blocked = queries.field("blocked").long() ?: 0,
                percentBlocked = queries.field("percent_blocked").double() ?: 0.0,
                gravityDomains = stats.field("gravity").field("domains_being_blocked").long() ?: 0,
                activeClients = stats.field("clients").field("active").long() ?: 0,
            ),
        )
    }

    private fun v6Blocking(state: JsonElement?): Pair<Blocking, Long?> {
        val raw = state.field("blocking")
        val blocking = when (raw.string()?.lowercase()) {
            "enabled", "true" -> Blocking.ON
            "disabled", "false" -> Blocking.OFF
            else -> Blocking.UNKNOWN
        }
        // "timer" is the number of seconds until the server flips the state back, or null.
        val seconds = state.field("timer").double()
        val resumesAt = if (blocking == Blocking.OFF && seconds != null && seconds > 0) {
            SystemClock.elapsedRealtime() + (seconds * 1000).toLong()
        } else {
            null
        }
        return blocking to resumesAt
    }

    private fun v6Domains(root: JsonElement?): List<Ranked>? =
        (root.field("domains") as? JsonArray)?.mapNotNull { item ->
            val name = item.field("domain").string()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Ranked(name, item.field("count").long() ?: 0)
        }

    private fun v6Clients(root: JsonElement?): List<Ranked>? =
        (root.field("clients") as? JsonArray)?.mapNotNull { item ->
            val ip = item.field("ip").string().orEmpty()
            val name = item.field("name").string().orEmpty()
            if (ip.isBlank() && name.isBlank()) return@mapNotNull null
            val count = item.field("count").long() ?: 0
            if (name.isBlank() || name == ip) Ranked(ip, count) else Ranked(name, count, ip.takeIf { it.isNotBlank() })
        }

    private suspend fun v5Summary(profile: Profile): PiholeData {
        val root = v5(profile, "admin/api.php?summaryRaw") as? JsonObject ?: throw ApiException(401, "")
        return PiholeData(
            version = 5,
            blocking = v5Blocking(root),
            summary = PiholeSummary(
                queries = root.field("dns_queries_today").long() ?: 0,
                blocked = root.field("ads_blocked_today").long() ?: 0,
                percentBlocked = root.field("ads_percentage_today").double() ?: 0.0,
                gravityDomains = root.field("domains_being_blocked").long() ?: 0,
                activeClients = root.field("unique_clients").long() ?: 0,
            ),
        )
    }

    private fun v5Blocking(root: JsonElement?): Blocking = when (root.field("status").string()?.lowercase()) {
        "enabled" -> Blocking.ON
        "disabled" -> Blocking.OFF
        else -> Blocking.UNKNOWN
    }

    /** Version 5 sends {"name": count, …}, already sorted; an empty list comes as []. */
    private fun countMap(element: JsonElement): List<Ranked>? = when (element) {
        is JsonObject -> element.entries
            .map { (name, count) -> Ranked(name, count.long() ?: 0) }
            .sortedByDescending { it.count }
        is JsonArray -> emptyList()
        else -> null
    }

    /** Version 5 names clients "hostname|address", or just the address. */
    private fun splitClient(item: Ranked): Ranked {
        val name = item.label.substringBefore('|')
        val ip = item.label.substringAfter('|', "")
        return when {
            name.isBlank() -> item.copy(label = ip)
            ip.isBlank() || ip == name -> item.copy(label = name)
            else -> item.copy(label = name, detail = ip)
        }
    }

    // -----------------------------------------------------------------------------------------
    // Switching
    // -----------------------------------------------------------------------------------------

    /** Turns blocking on or off. [seconds] (off only) makes the server turn it back on by itself. */
    suspend fun setBlocking(profile: Profile, enabled: Boolean, seconds: Int? = null) {
        if (isV5(profile)) {
            val path = when {
                enabled -> "admin/api.php?enable"
                seconds != null -> "admin/api.php?disable=$seconds"
                else -> "admin/api.php?disable"
            }
            // A wrong token gives "[]" instead of the new status.
            if (v5(profile, path) !is JsonObject) throw ApiException(401, "")
        } else {
            val body = buildJsonObject {
                put("blocking", enabled)
                if (!enabled && seconds != null) put("timer", seconds) else put("timer", JsonNull)
            }.toString()
            v6(profile) { it.fire("POST", "api/dns/blocking", body) }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Plumbing
    // -----------------------------------------------------------------------------------------

    private fun isV5(profile: Profile): Boolean = profile.credentials[KEY_VERSION] == "5"

    private fun authQuery(token: String?): Map<String, String?> = mapOf("auth" to token?.takeIf { it.isNotBlank() })

    private suspend fun v5(profile: Profile, path: String): JsonElement? {
        val current = Rack.profiles.find(profile.id) ?: profile
        return parse(ApiClient(current.endpoint).text("GET", path, authQuery(current.credentials[KEY_SECRET])))
    }

    private fun v6Client(endpoint: Endpoint, sid: String?): ApiClient =
        ApiClient(endpoint, if (sid.isNullOrBlank()) emptyMap() else mapOf("X-FTL-SID" to sid))

    /**
     * Runs [call] with the stored session. When the server says the session is gone (401),
     * signs in again once, stores the new session id and repeats the call.
     */
    private suspend fun <T> v6(profile: Profile, call: suspend (ApiClient) -> T): T {
        val current = Rack.profiles.find(profile.id) ?: profile
        val sid = current.credentials[KEY_SID].orEmpty()
        try {
            return call(v6Client(current.endpoint, sid))
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            val fresh = renew(current, sid) ?: throw e
            return call(v6Client(current.endpoint, fresh))
        }
    }

    /** Returns a session id other than [stale], or null when there is no secret to sign in with. */
    private suspend fun renew(profile: Profile, stale: String): String? = renewLock.withLock {
        val latest = Rack.profiles.find(profile.id) ?: profile
        // Another call may have signed in while this one waited for the lock.
        val stored = latest.credentials[KEY_SID].orEmpty()
        if (stored.isNotEmpty() && stored != stale) return@withLock stored

        val secret = latest.credentials[KEY_SECRET].orEmpty()
        if (secret.isEmpty()) return@withLock null
        val sid = openSession(latest.endpoint, secret)
        if (sid.isEmpty()) return@withLock null
        Rack.profiles.setCredentials(latest.id, latest.credentials + (KEY_SID to sid))
        sid
    }

    /** For the parts of the screen that are simply left out when the server cannot provide them. */
    private suspend fun <T> optional(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun parse(text: String): JsonElement? =
        if (text.isBlank()) null else Net.json.parseToJsonElement(text)
}

// ---------------------------------------------------------------------------------------------
// Forgiving JSON access: servers differ by version and sometimes send numbers as text.
// ---------------------------------------------------------------------------------------------

private fun JsonElement?.field(name: String): JsonElement? = (this as? JsonObject)?.get(name)

private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private fun JsonElement?.double(): Double? = string()?.replace(",", "")?.trim()?.toDoubleOrNull()

private fun JsonElement?.long(): Long? = double()?.toLong()

private fun JsonElement?.bool(): Boolean? = when (string()?.lowercase()) {
    "true", "1" -> true
    "false", "0" -> false
    else -> null
}
