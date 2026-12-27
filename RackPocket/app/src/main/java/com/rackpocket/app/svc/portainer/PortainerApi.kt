package com.rackpocket.app.svc.portainer

import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.net.ApiClient
import com.rackpocket.app.core.net.ApiException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream

// ---------------------------------------------------------------------------------------------
// Models. Every field has a default because servers of different versions leave things out.
// ---------------------------------------------------------------------------------------------

@Serializable
data class PortainerEnvironment(
    @SerialName("Id") val id: Int = 0,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: Int = 1,
    @SerialName("URL") val url: String = "",
    @SerialName("Status") val status: Int = 1,
    @SerialName("Snapshots") val snapshots: List<PortainerSnapshot> = emptyList(),
) {
    val snapshot: PortainerSnapshot? get() = snapshots.firstOrNull()

    /** Status 2 means Portainer could not reach the environment the last time it tried. */
    val isUp: Boolean get() = status != 2

    /** 1 Docker, 2 agent, 4 edge agent; 3 is Azure and 5 to 7 are Kubernetes. */
    val isDocker: Boolean get() = type !in setOf(3, 5, 6, 7)
}

@Serializable
data class PortainerSnapshot(
    @SerialName("RunningContainerCount") val running: Int = 0,
    @SerialName("StoppedContainerCount") val stopped: Int = 0,
    @SerialName("ImageCount") val images: Int = 0,
    @SerialName("VolumeCount") val volumes: Int = 0,
    @SerialName("StackCount") val stacks: Int = 0,
) {
    val total: Int get() = running + stopped
}

@Serializable
data class PortainerContainer(
    @SerialName("Id") val id: String = "",
    @SerialName("Names") val names: List<String> = emptyList(),
    @SerialName("Image") val image: String = "",
    @SerialName("Command") val command: String = "",
    /** Seconds since 1970. */
    @SerialName("Created") val created: Long = 0,
    @SerialName("State") val state: String = "",
    @SerialName("Status") val status: String = "",
    @SerialName("Ports") val ports: List<PortainerPort> = emptyList(),
) {
    val name: String get() = names.firstOrNull()?.trimStart('/')?.takeIf { it.isNotBlank() } ?: id.take(12)
    val isRunning: Boolean get() = state == "running"
    val isPaused: Boolean get() = state == "paused"
    val isActive: Boolean get() = isRunning || isPaused || state == "restarting"
}

@Serializable
data class PortainerPort(
    @SerialName("IP") val ip: String = "",
    @SerialName("PrivatePort") val privatePort: Int = 0,
    @SerialName("PublicPort") val publicPort: Int = 0,
    @SerialName("Type") val type: String = "tcp",
)

@Serializable
data class PortainerDockerInfo(
    @SerialName("Images") val images: Int? = null,
)

@Serializable
data class PortainerVolumes(
    @SerialName("Volumes") val volumes: List<PortainerVolume> = emptyList(),
)

@Serializable
data class PortainerVolume(@SerialName("Name") val name: String = "")

@Serializable
data class PortainerStack(
    @SerialName("Id") val id: Int = 0,
    @SerialName("Name") val name: String = "",
    /** 1 Swarm, 2 Compose, 3 Kubernetes. */
    @SerialName("Type") val type: Int = 0,
    @SerialName("EndpointId") val environmentId: Int = 0,
    /** 1 active, 2 inactive. */
    @SerialName("Status") val status: Int = 1,
)

enum class ContainerAction(val verb: String) {
    START("start"), STOP("stop"), RESTART("restart"), PAUSE("pause"), RESUME("unpause")
}

// ---------------------------------------------------------------------------------------------
// Calls
// ---------------------------------------------------------------------------------------------

class PortainerApi(endpoint: Endpoint, token: String) {
    constructor(profile: Profile) : this(profile.endpoint, profile.credentials[TOKEN].orEmpty())

    private val client = ApiClient(endpoint, mapOf("X-API-Key" to token))

    /** Cheapest call that needs a valid token. */
    suspend fun probe() {
        client.get<List<PortainerEnvironment>>("api/endpoints", mapOf("limit" to "1"))
    }

    suspend fun environments(): List<PortainerEnvironment> = client.get("api/endpoints")

    suspend fun stacks(): List<PortainerStack> = client.get("api/stacks")

    suspend fun containers(environmentId: Int): List<PortainerContainer> =
        client.get(docker(environmentId, "containers/json"), mapOf("all" to "1"))

    /** One container in the same shape as the list gives it, or null when it is gone. */
    suspend fun container(environmentId: Int, containerId: String): PortainerContainer? =
        client.get<List<PortainerContainer>>(
            docker(environmentId, "containers/json"),
            mapOf("all" to "1", "filters" to """{"id":["$containerId"]}"""),
        ).firstOrNull { it.id == containerId }

    suspend fun imageCount(environmentId: Int): Int? =
        client.get<PortainerDockerInfo>(docker(environmentId, "info")).images

    suspend fun volumeCount(environmentId: Int): Int =
        client.get<PortainerVolumes>(docker(environmentId, "volumes")).volumes.size

    suspend fun act(environmentId: Int, containerId: String, action: ContainerAction) {
        try {
            client.fire("POST", docker(environmentId, "containers/$containerId/${action.verb}"))
        } catch (e: ApiException) {
            // Docker answers 304 when the container is already in the state that was asked for.
            if (e.status != 304) throw e
        }
    }

    suspend fun logs(environmentId: Int, containerId: String, tail: Int): String =
        decodeDockerLog(
            client.bytes(
                "GET",
                docker(environmentId, "containers/$containerId/logs"),
                mapOf("stdout" to "1", "stderr" to "1", "tail" to tail.toString()),
            )
        )

    private fun docker(environmentId: Int, path: String) = "api/endpoints/$environmentId/docker/$path"

    companion object {
        const val TOKEN = "token"
    }
}

// ---------------------------------------------------------------------------------------------
// Log decoding
// ---------------------------------------------------------------------------------------------

private val ansiCodes = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")

/**
 * Docker multiplexes stdout and stderr of containers without a TTY: each chunk starts with an
 * 8-byte header (stream number, three zero bytes, big-endian payload length). Containers with a
 * TTY send plain text. If the bytes do not look like a clean run of frames they are taken as text.
 */
fun decodeDockerLog(data: ByteArray): String {
    val text = String(unframe(data) ?: data, Charsets.UTF_8)
    return ansiCodes.replace(text, "").replace("\r\n", "\n").replace('\r', '\n').trimEnd()
}

private fun unframe(data: ByteArray): ByteArray? {
    if (data.size < 8) return null
    val out = ByteArrayOutputStream(data.size)
    var at = 0
    while (at < data.size) {
        if (data.size - at < 8) return null
        val stream = data[at].toInt()
        if (stream !in 0..2 || data[at + 1].toInt() != 0 || data[at + 2].toInt() != 0 || data[at + 3].toInt() != 0) return null
        val length = ((data[at + 4].toLong() and 0xFF) shl 24) or
            ((data[at + 5].toLong() and 0xFF) shl 16) or
            ((data[at + 6].toLong() and 0xFF) shl 8) or
            (data[at + 7].toLong() and 0xFF)
        at += 8
        // A cut-off last frame still has useful text in it.
        val take = minOf(length, (data.size - at).toLong()).toInt()
        out.write(data, at, take)
        at += take
    }
    return out.toByteArray()
}
