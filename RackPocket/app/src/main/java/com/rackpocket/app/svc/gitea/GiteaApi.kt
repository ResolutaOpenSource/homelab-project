package com.rackpocket.app.svc.gitea

import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.net.ApiClient
import com.rackpocket.app.core.net.Net
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.IOException

/** The handful of Gitea / Forgejo REST calls the app uses (all under /api/v1, all read-only). */
internal class GiteaApi(private val client: ApiClient) {

    constructor(endpoint: Endpoint, token: String) :
        this(ApiClient(endpoint, mapOf("Authorization" to "token $token", "Accept" to "application/json")))

    constructor(profile: Profile) : this(profile.endpoint, profile.credentials[KEY_TOKEN].orEmpty())

    suspend fun me(): GiteaUser = client.get("$ROOT/user")

    /** Repositories the signed-in user owns or can access as a member. Pages start at 1. */
    suspend fun myRepos(page: Int, limit: Int): List<GiteaRepo> =
        client.get("$ROOT/user/repos", paging(page, limit))

    suspend fun branches(repo: GiteaRepo): List<GiteaBranch> {
        val all = ArrayList<GiteaBranch>()
        val seen = HashSet<String>()
        // Servers cap the page size, so keep asking until a page brings nothing new.
        for (page in 1..20) {
            val batch: List<GiteaBranch> = client.get("${base(repo)}/branches", paging(page, 50))
            val fresh = batch.filter { it.name.isNotBlank() && seen.add(it.name) }
            all += fresh
            if (fresh.isEmpty()) break
        }
        return all
    }

    /** Lists a folder ("" is the repository root). */
    suspend fun folder(repo: GiteaRepo, path: String, ref: String?): List<GiteaContent> {
        val element = Net.json.parseToJsonElement(client.text("GET", contentsPath(repo, path), mapOf("ref" to ref)))
        return when (element) {
            is JsonArray -> Net.json.decodeFromJsonElement(element)
            is JsonObject -> listOf(Net.json.decodeFromJsonElement(element))
            else -> emptyList()
        }
    }

    /** One file including its content. */
    suspend fun file(repo: GiteaRepo, path: String, ref: String?): GiteaContent {
        val element = Net.json.parseToJsonElement(client.text("GET", contentsPath(repo, path), mapOf("ref" to ref)))
        if (element !is JsonObject) throw IOException("Not a file: $path")
        return Net.json.decodeFromJsonElement(element)
    }

    suspend fun commits(repo: GiteaRepo, ref: String?, page: Int, limit: Int): List<GiteaCommit> =
        client.get(
            "${base(repo)}/commits",
            paging(page, limit) + mapOf(
                "sha" to ref,
                // Skip the expensive extras; only the summary is shown.
                "stat" to "false",
                "verification" to "false",
                "files" to "false",
            ),
        )

    /** Open issues ([pulls] false) or open pull requests ([pulls] true). */
    suspend fun issues(repo: GiteaRepo, pulls: Boolean, page: Int, limit: Int): List<GiteaIssue> =
        client.get(
            "${base(repo)}/issues",
            paging(page, limit) + mapOf("state" to "open", "type" to if (pulls) "pulls" else "issues"),
        )

    private fun paging(page: Int, limit: Int): Map<String, String?> =
        mapOf("page" to page.toString(), "limit" to limit.toString())

    private fun base(repo: GiteaRepo) = "$ROOT/repos/${segment(repo.ownerName)}/${segment(repo.name)}"

    private fun contentsPath(repo: GiteaRepo, path: String): String {
        val parts = path.split('/').filter { it.isNotEmpty() }
        return if (parts.isEmpty()) "${base(repo)}/contents"
        else "${base(repo)}/contents/" + parts.joinToString("/") { segment(it) }
    }

    companion object {
        const val KEY_TOKEN = "token"
        const val KEY_LOGIN = "login"
        private const val ROOT = "api/v1"

        /**
         * Percent-encodes one path segment. ApiClient hands the path to OkHttp as a URL string, where a raw
         * '#' or '?' would end the path, so everything but RFC 3986 unreserved characters is escaped here.
         */
        fun segment(raw: String): String {
            val out = StringBuilder(raw.length + 8)
            for (b in raw.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                val ch = c.toChar()
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '~' ||
                    (ch == '.' && raw != "." && raw != "..")
                ) {
                    out.append(ch)
                } else {
                    out.append('%').append(HEX[c shr 4]).append(HEX[c and 0x0F])
                }
            }
            return out.toString()
        }

        private const val HEX = "0123456789ABCDEF"
    }
}
