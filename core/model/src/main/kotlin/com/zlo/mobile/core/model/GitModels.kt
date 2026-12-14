package com.zlo.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class GitDiffScope(val queryValue: String) {
    @SerialName("working")
    WORKING("working"),

    @SerialName("staged")
    STAGED("staged"),

    @SerialName("unstaged")
    UNSTAGED("unstaged"),

    @SerialName("turn")
    TURN("turn"),
}

@Serializable
data class GitBranch(
    val name: String = "",
    val upstream: String? = null,
    val ahead: Int = 0,
    val behind: Int = 0,
)

@Serializable
data class GitChange(
    val path: String,
    val from: String? = null,
    val index: String = " ",
    val worktree: String = " ",
) {
    val isStaged: Boolean get() = index.isNotBlank() && index != "?" && index != " "
    val isUntracked: Boolean get() = index == "?" && worktree == "?"
    val displayStatus: String
        get() = when {
            isUntracked -> "U"
            index != " " && worktree != " " -> "$index$worktree"
            index != " " -> index
            else -> worktree.ifBlank { "M" }
        }
}

@Serializable
data class GitStatusView(
    @SerialName("repo_root") val repoRoot: String = "",
    val branch: GitBranch = GitBranch(),
    val changes: List<GitChange> = emptyList(),
    val truncated: Boolean = false,
    val checkpoint: Boolean = false,
)

@Serializable
data class GitPatchView(
    val patch: String = "",
    val truncated: Boolean = false,
)

@Serializable
data class GitCommit(
    val sha: String,
    val parents: List<String> = emptyList(),
    val author: String = "",
    val time: Long = 0L,
    val refs: List<String> = emptyList(),
    val subject: String = "",
)

@Serializable
data class GitLogView(
    val commits: List<GitCommit> = emptyList(),
)

@Serializable
data class GitChangeResult(
    val status: GitStatusView,
    val note: String? = null,
)

sealed interface ThreadGitAction {
    data class Stage(val paths: List<String>) : ThreadGitAction
    data class Unstage(val paths: List<String>) : ThreadGitAction
    data class Discard(val path: String) : ThreadGitAction
    data object UndoTurn : ThreadGitAction
    data object KeepTurn : ThreadGitAction
}
