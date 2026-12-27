package com.rackpocket.app.svc.gitea

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Only the fields the app shows. Everything has a default so older or newer servers still parse.

@Serializable
internal data class GiteaUser(
    val id: Long = 0,
    val login: String = "",
    @SerialName("full_name") val fullName: String = "",
    @SerialName("avatar_url") val avatarUrl: String = "",
    @SerialName("followers_count") val followers: Int = 0,
    @SerialName("following_count") val following: Int = 0,
    @SerialName("starred_repos_count") val starred: Int = 0,
)

@Serializable
internal data class GiteaRepo(
    val id: Long = 0,
    val owner: GiteaUser = GiteaUser(),
    val name: String = "",
    @SerialName("full_name") val fullName: String = "",
    val description: String = "",
    val language: String = "",
    val private: Boolean = false,
    val fork: Boolean = false,
    val archived: Boolean = false,
    val mirror: Boolean = false,
    val empty: Boolean = false,
    @SerialName("stars_count") val stars: Int = 0,
    @SerialName("open_issues_count") val openIssues: Int = 0,
    @SerialName("open_pr_counter") val openPulls: Int = 0,
    @SerialName("default_branch") val defaultBranch: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
) {
    val ownerName: String get() = owner.login.ifBlank { fullName.substringBefore('/', "") }
    val title: String get() = fullName.ifBlank { "$ownerName/$name" }
}

@Serializable
internal data class GiteaBranch(val name: String = "")

/** An entry of a folder listing, or a single file with its (base64) content. */
@Serializable
internal data class GiteaContent(
    val name: String = "",
    val path: String = "",
    val type: String = "",
    val size: Long = 0,
    val encoding: String? = null,
    val content: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
) {
    val isDir: Boolean get() = type == "dir"
}

@Serializable
internal data class GiteaSignature(
    val name: String = "",
    val date: String = "",
)

@Serializable
internal data class GiteaCommitBody(
    val message: String = "",
    val author: GiteaSignature = GiteaSignature(),
)

@Serializable
internal data class GiteaCommit(
    val sha: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val commit: GiteaCommitBody = GiteaCommitBody(),
    val author: GiteaUser? = null,
)

@Serializable
internal data class GiteaLabel(
    val id: Long = 0,
    val name: String = "",
    val color: String = "",
)

/** Issues and pull requests share this shape in the issues endpoint. */
@Serializable
internal data class GiteaIssue(
    val id: Long = 0,
    val number: Long = 0,
    val title: String = "",
    val user: GiteaUser? = null,
    val labels: List<GiteaLabel> = emptyList(),
    val comments: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
)
