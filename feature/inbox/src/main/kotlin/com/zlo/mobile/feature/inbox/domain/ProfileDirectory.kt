package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.ProfileInfo

data class ProfileCardModel(
    val profileId: String,
    val displayName: String,
    val section: String?,
    val folder: String?,
    val gitBranch: String?,
    val lastUsedAt: Long,
    val iconRevision: String?,
    val needsInputCount: Int,
    val runningCount: Int,
    val threadCount: Long,
    val defaultProvider: String?,
    val defaultModel: String?,
) {
    /** "~/Dev/ZLO mobile" style path: home folder collapsed, at most the last 3 segments. */
    val shortFolder: String?
        get() = folder?.let(ProfileDirectory::shortenPath)
}

data class ProfileSectionModel(
    val title: String,
    val profiles: List<ProfileCardModel>,
)

object ProfileDirectory {

    const val OTHER_SECTION = "Other"

    /**
     * Merges inbox profiles (recency, icon revision) with full [ProfileInfo] records
     * (thread counts, defaults) and live row counts, then groups them by section.
     * Sections are ordered by their most recently used profile, with "Other" (no
     * section) last. Profiles that only appear on rows still get a card.
     */
    fun build(
        inbox: InboxListResponse,
        infos: List<ProfileInfo> = emptyList(),
        patches: Map<String, RowPatch> = emptyMap(),
    ): List<ProfileSectionModel> {
        val rows = InboxOrganizer.applyPatches(inbox.rows, patches)
        class Counts(var needs: Int = 0, var running: Int = 0, var total: Long = 0, var latest: Long = 0)
        val counts = HashMap<String, Counts>()
        for (row in rows) {
            val c = counts.getOrPut(row.profileId) { Counts() }
            c.total++
            if (row.lastActivityAt > c.latest) c.latest = row.lastActivityAt
            if (InboxOrganizer.isSettled(row)) continue
            if (row.isNeedsInput) c.needs++
            if (row.isLiveWorking) c.running++
        }

        val infoById = infos.associateBy { it.profileId }
        val inboxById = inbox.profiles.associateBy { it.profileId }
        val ids = LinkedHashSet<String>()
        inbox.profiles.forEach { ids += it.profileId }
        infos.forEach { ids += it.profileId }
        rows.forEach { ids += it.profileId }

        val cards = ids.map { id ->
            val ip = inboxById[id]
            val info = infoById[id]
            val c = counts[id]
            ProfileCardModel(
                profileId = id,
                displayName = ip?.displayName ?: info?.displayName ?: id,
                section = (ip?.section ?: info?.section)?.trim()?.takeIf { it.isNotEmpty() },
                folder = ip?.folder ?: info?.workingFolder ?: info?.effectiveFolder?.takeIf { it.isNotBlank() },
                gitBranch = ip?.gitBranch ?: info?.gitBranch,
                lastUsedAt = maxOf(ip?.lastUsedAt ?: 0L, info?.lastUsedAt ?: 0L, c?.latest ?: 0L),
                iconRevision = ip?.iconRevision,
                needsInputCount = c?.needs ?: 0,
                runningCount = c?.running ?: 0,
                threadCount = info?.threadCount?.takeIf { it > 0 } ?: c?.total ?: 0L,
                defaultProvider = info?.defaultProvider,
                defaultModel = info?.defaultModel,
            )
        }

        val bySection = cards.groupBy { it.section ?: OTHER_SECTION }
        val recentFirst = compareByDescending<ProfileCardModel> { it.lastUsedAt }.thenBy { it.displayName.lowercase() }
        return bySection.entries
            .map { (title, list) -> ProfileSectionModel(title, list.sortedWith(recentFirst)) }
            .sortedWith(
                compareBy<ProfileSectionModel> { if (it.title == OTHER_SECTION) 1 else 0 }
                    .thenByDescending { s -> s.profiles.maxOfOrNull { it.lastUsedAt } ?: 0L }
                    .thenBy { it.title.lowercase() },
            )
    }

    fun shortenPath(path: String): String {
        val trimmed = path.trim().trimEnd('/')
        if (trimmed.isEmpty()) return path
        val home = Regex("^/(Users|home)/[^/]+").find(trimmed)
        val rest = if (home != null) "~" + trimmed.substring(home.range.last + 1) else trimmed
        val parts = rest.split('/').filter { it.isNotEmpty() }
        return if (parts.size <= 3) {
            if (rest.startsWith("/")) "/" + parts.joinToString("/") else parts.joinToString("/")
        } else {
            "…/" + parts.takeLast(2).joinToString("/")
        }
    }

    /** Active (non-settled) rows for [profileId]; used for header counts. */
    fun activeRows(rows: List<InboxRow>, profileId: String): List<InboxRow> =
        rows.filter { it.profileId == profileId && !InboxOrganizer.isSettled(it) }
}
