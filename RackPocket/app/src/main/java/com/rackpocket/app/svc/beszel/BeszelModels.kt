package com.rackpocket.app.svc.beszel

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// ---------------------------------------------------------------------------------------------
// Wire format (PocketBase collections). Everything has a default so partial answers still decode.
// ---------------------------------------------------------------------------------------------

@Serializable
data class BeszelAuthAnswer(val token: String = "")

@Serializable
data class BeszelPage<T>(val items: List<T> = emptyList(), val totalItems: Int = 0)

/** One row of the `systems` collection. [info] is kept raw because its keys differ between versions. */
@Serializable
data class BeszelSystemRecord(
    val id: String = "",
    val name: String = "",
    val host: String = "",
    val status: String = "",
    val info: JsonElement = JsonNull,
)

/** One row of `system_stats` or `container_stats`; [stats] is an object for the former, an array for the latter. */
@Serializable
data class BeszelStatsRecord(
    val id: String = "",
    val created: String = "",
    val stats: JsonElement = JsonNull,
)

/** Optional `system_details` row (newer hubs keep static host facts there instead of in `info`). */
@Serializable
data class BeszelDetailsRecord(
    val hostname: String = "",
    val kernel: String = "",
    val cpu: String = "",
    val cores: Int = 0,
    val threads: Int = 0,
    val os_name: String = "",
)

// ---------------------------------------------------------------------------------------------
// What the screens use
// ---------------------------------------------------------------------------------------------

enum class BeszelStatus { UP, DOWN, PAUSED, PENDING, UNKNOWN }

data class BeszelSystem(
    val id: String,
    val name: String,
    val host: String,
    val status: BeszelStatus,
    val cpu: Double?,
    val memory: Double?,
    val disk: Double?,
    val uptimeSeconds: Long?,
    val agentVersion: String?,
    val hostname: String?,
    val kernel: String?,
    val cpuModel: String?,
    val cores: Int?,
    val threads: Int?,
    val loadAverage: List<Double>,
)

/** One minute of history. Sizes are bytes, rates are bytes per second. */
data class BeszelSample(
    val cpu: Double?,
    val memoryPercent: Double?,
    val memoryUsed: Long?,
    val memoryTotal: Long?,
    val diskPercent: Double?,
    val diskUsed: Long?,
    val diskTotal: Long?,
    val netSent: Long?,
    val netReceived: Long?,
    val diskRead: Long?,
    val diskWrite: Long?,
    val temperatures: List<Pair<String, Double>>,
)

data class BeszelContainer(val name: String, val cpu: Double?, val memory: Long?)

data class BeszelDetail(
    val system: BeszelSystem,
    /** Oldest first. */
    val history: List<BeszelSample>,
    val containers: List<BeszelContainer>,
)

// ---------------------------------------------------------------------------------------------
// Defensive JSON reading
// ---------------------------------------------------------------------------------------------

private const val GB = 1024.0 * 1024.0 * 1024.0
private const val MB = 1024.0 * 1024.0

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject

private fun JsonElement?.number(): Double? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.content.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** First of [keys] that holds a number (numbers sent as text count too). */
private fun JsonObject.num(vararg keys: String): Double? = keys.firstNotNullOfOrNull { this[it].number() }

private fun JsonObject.str(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    val p = this[key] as? JsonPrimitive
    if (p == null || p is JsonNull) null else p.content.trim().takeIf { it.isNotEmpty() }
}

private fun Double.scaled(unit: Double): Long = (this * unit).toLong()

fun BeszelSystemRecord.toSystem(details: BeszelDetailsRecord? = null): BeszelSystem {
    val i = info.obj() ?: JsonObject(emptyMap())
    // Load average: an array in recent agents, three separate keys in older ones.
    val load = (i["la"] as? JsonArray)?.mapNotNull { it.number() }?.takeIf { it.isNotEmpty() }
        ?: listOfNotNull(i.num("l1"), i.num("l5"), i.num("l15")).takeIf { it.size == 3 }
        ?: emptyList()
    return BeszelSystem(
        id = id,
        name = name.ifBlank { host },
        host = host,
        status = when (status.lowercase()) {
            "up" -> BeszelStatus.UP
            "down" -> BeszelStatus.DOWN
            "paused" -> BeszelStatus.PAUSED
            "pending" -> BeszelStatus.PENDING
            else -> BeszelStatus.UNKNOWN
        },
        cpu = i.num("cpu"),
        memory = i.num("mp"),
        disk = i.num("dp"),
        uptimeSeconds = i.num("u")?.toLong()?.takeIf { it > 0 },
        agentVersion = i.str("v"),
        hostname = i.str("h") ?: details?.hostname?.takeIf { it.isNotBlank() },
        kernel = i.str("k") ?: details?.kernel?.takeIf { it.isNotBlank() },
        cpuModel = i.str("m") ?: details?.cpu?.takeIf { it.isNotBlank() },
        cores = i.num("c")?.toInt()?.takeIf { it > 0 } ?: details?.cores?.takeIf { it > 0 },
        threads = i.num("t")?.toInt()?.takeIf { it > 0 } ?: details?.threads?.takeIf { it > 0 },
        loadAverage = load,
    )
}

fun BeszelStatsRecord.toSample(): BeszelSample? {
    val s = stats.obj() ?: return null
    // Newer agents report network as "b": [sent, received] in bytes/s; older ones as ns/nr in MB/s.
    val band = (s["b"] as? JsonArray)?.map { it.number() }
    val temps = s["t"].obj()
        ?.mapNotNull { (name, value) -> value.number()?.let { name to it } }
        ?.sortedBy { it.first.lowercase() }
        ?: emptyList()
    return BeszelSample(
        cpu = s.num("cpu"),
        memoryPercent = s.num("mp"),
        memoryUsed = s.num("mu")?.scaled(GB),
        memoryTotal = s.num("m")?.scaled(GB),
        diskPercent = s.num("dp"),
        diskUsed = s.num("du")?.scaled(GB),
        diskTotal = s.num("d")?.scaled(GB),
        netSent = band?.getOrNull(0)?.toLong() ?: s.num("ns")?.scaled(MB),
        netReceived = band?.getOrNull(1)?.toLong() ?: s.num("nr")?.scaled(MB),
        diskRead = s.num("dr")?.scaled(MB),
        diskWrite = s.num("dw")?.scaled(MB),
        temperatures = temps,
    )
}

/** `container_stats.stats` is a list of {n: name, c: cpu %, m: memory in MB, …}. */
fun BeszelStatsRecord.toContainers(): List<BeszelContainer> {
    val list = stats as? JsonArray ?: return emptyList()
    return list.mapNotNull { item ->
        val o = item.obj() ?: return@mapNotNull null
        val name = o.str("n") ?: return@mapNotNull null
        BeszelContainer(name = name, cpu = o.num("c"), memory = o.num("m")?.scaled(MB))
    }.sortedWith(compareByDescending<BeszelContainer> { it.cpu ?: -1.0 }.thenBy { it.name.lowercase() })
}
