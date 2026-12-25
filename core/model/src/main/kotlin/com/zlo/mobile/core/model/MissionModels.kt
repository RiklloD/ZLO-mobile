package com.zlo.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Mission Control's wire types (`/api/webchat/v2/mission/…`): profile → project (a root thread
 * and its goal) → task (a delegated child) → subagents (counted). Settled work is not on the
 * map: it is counts, notches, and the ledger. Names follow the server's contract
 * (`ironclaw_product_contracts::mission`). Every enum has an UNKNOWN for what a newer computer adds.
 */

@Serializable
enum class OutcomeSource {
    @SerialName("task_model") TASK_MODEL,
    @SerialName("child_result") CHILD_RESULT,
    @SerialName("excerpt") EXCERPT,
    @SerialName("error") ERROR,
    UNKNOWN,
}

@Serializable
enum class MapProjectState {
    @SerialName("planning") PLANNING,
    @SerialName("open") OPEN,

    /** Everything finished and the person has not read what came of it. */
    @SerialName("complete_unread") COMPLETE_UNREAD,
    @SerialName("complete_read") COMPLETE_READ,
    @SerialName("parked") PARKED,
    UNKNOWN,
}

@Serializable
enum class MapTaskState {
    @SerialName("queued") QUEUED,
    @SerialName("working") WORKING,
    @SerialName("needs_you") NEEDS_YOU,
    @SerialName("limited") LIMITED,
    @SerialName("new_result") NEW_RESULT,
    @SerialName("done") DONE,
    @SerialName("broken") BROKEN,
    UNKNOWN,
}

/** The computer a project or task runs on, when it is not the one that was asked. */
@Serializable
data class MapEnvironment(
    @SerialName("environment_id") val environmentId: String = "",
    val label: String = "",
    val reachable: Boolean = true,
)

/** A document a finished turn hands over; [path] is on the computer it ran on. */
@Serializable
data class MadeFile(val name: String = "", val path: String = "")

/** What a finished turn changed in the code. [mixed]: another turn worked in the same folder. */
@Serializable
data class CodeChange(
    val files: Int = 0,
    val added: Int = 0,
    val removed: Int = 0,
    val mixed: Boolean = false,
    val undone: Boolean = false,
)

@Serializable
enum class PlanStepStatus {
    @SerialName("pending") PENDING,
    @SerialName("in_progress") IN_PROGRESS,
    @SerialName("completed") COMPLETED,
    UNKNOWN,
}

@Serializable
data class WorkStep(val what: String = "", val status: PlanStepStatus = PlanStepStatus.UNKNOWN)

/** How far a working thread is, by the steps it set itself. [before] steps come before the first listed. */
@Serializable
data class WorkPlan(
    val done: Int = 0,
    val total: Int = 0,
    val now: String? = null,
    val since: Long? = null,
    val before: Int = 0,
    val steps: List<WorkStep> = emptyList(),
)

/** When its agent was last heard, and how many of its last calls were the same few over and over. */
@Serializable
data class WorkPulse(
    @SerialName("heard_at") val heardAt: Long = 0L,
    val again: Int = 0,
)

@Serializable
data class MapTask(
    @SerialName("thread_id") val threadId: String,
    val title: String = "",
    val state: MapTaskState = MapTaskState.UNKNOWN,
    @SerialName("working_since") val workingSince: Long? = null,
    @SerialName("last_activity_at") val lastActivityAt: Long = 0L,
    @SerialName("limit_reset_at") val limitResetAt: Long? = null,
    val outcome: String? = null,
    @SerialName("outcome_source") val outcomeSource: OutcomeSource? = null,
    val made: List<MadeFile> = emptyList(),
    val changed: CodeChange? = null,
    @SerialName("live_verb") val liveVerb: String? = null,
    val plan: WorkPlan? = null,
    val pulse: WorkPulse? = null,
    val engine: InboxEngine = InboxEngine(),
    @SerialName("runs_on") val runsOn: MapEnvironment? = null,
    @SerialName("worktree_branch") val worktreeBranch: String? = null,
    @SerialName("live_subagents") val liveSubagents: Int = 0,
    @SerialName("total_subagents") val totalSubagents: Int = 0,
    @SerialName("activity_seq") val activitySeq: Long = 0L,
)

@Serializable
data class EarlierResult(val text: String = "", val at: Long = 0L)

@Serializable
data class SettledQuestion(val question: String = "", val answer: String = "", val at: Long = 0L)

/** One project; [projectId] is its lead thread's id. */
@Serializable
data class MapProject(
    @SerialName("project_id") val projectId: String,
    @SerialName("lead_thread_id") val leadThreadId: String = projectId,
    val title: String = "",
    val goal: GoalRecord? = null,
    /** Pinned: it never settles or parks by itself. */
    val keep: Boolean = false,
    val state: MapProjectState = MapProjectState.UNKNOWN,
    val outcome: String? = null,
    @SerialName("outcome_source") val outcomeSource: OutcomeSource? = null,
    /** What came of its turns before [outcome] that the person has not seen, the latest first. */
    val earlier: List<EarlierResult> = emptyList(),
    @SerialName("earlier_more") val earlierMore: Int = 0,
    /** What the person would most likely ask for now. */
    val next: List<String> = emptyList(),
    val decided: List<SettledQuestion> = emptyList(),
    val made: List<MadeFile> = emptyList(),
    val changed: CodeChange? = null,
    @SerialName("live_verb") val liveVerb: String? = null,
    val plan: WorkPlan? = null,
    val pulse: WorkPulse? = null,
    @SerialName("working_since") val workingSince: Long? = null,
    @SerialName("last_activity_at") val lastActivityAt: Long = 0L,
    @SerialName("last_ended_at") val lastEndedAt: Long? = null,
    @SerialName("visited_at") val visitedAt: Long? = null,
    @SerialName("limit_reset_at") val limitResetAt: Long? = null,
    val engine: InboxEngine = InboxEngine(),
    @SerialName("runs_on") val runsOn: MapEnvironment? = null,
    @SerialName("worktree_branch") val worktreeBranch: String? = null,
    @SerialName("live_subagents") val liveSubagents: Int = 0,
    @SerialName("total_subagents") val totalSubagents: Int = 0,
    @SerialName("activity_seq") val activitySeq: Long = 0L,
    val tasks: List<MapTask> = emptyList(),
) {
    val displayTitle: String get() = title.trim().ifEmpty { "Untitled project" }
}

/** Where a profile stands as a whole, and what could come next. */
@Serializable
data class ProfileStanding(
    val text: String = "",
    val next: List<String> = emptyList(),
    @SerialName("written_at") val writtenAt: Long = 0L,
)

/** A day the person has to keep, as `2027-01-14`. */
@Serializable
data class MissionDate(
    @SerialName("date_id") val dateId: String,
    val day: String = "",
    val what: String = "",
    @SerialName("thread_id") val threadId: String? = null,
)

/** What holds for all work of a profile: a word of the person's, or what they answered. */
@Serializable
data class HeldWord(
    val id: String,
    val text: String = "",
    val question: String? = null,
    val at: Long = 0L,
    val everywhere: Boolean = false,
)

@Serializable
data class MapProfile(
    @SerialName("profile_id") val profileId: String,
    @SerialName("display_name") val displayName: String = profileId,
    @SerialName("icon_revision") val iconRevision: String? = null,
    val section: String? = null,
    val about: String? = null,
    val standing: ProfileStanding? = null,
    val dates: List<MissionDate> = emptyList(),
    val holds: List<HeldWord> = emptyList(),
    @SerialName("git_branch") val gitBranch: String? = null,
    val folder: String? = null,
    @SerialName("last_activity_at") val lastActivityAt: Long? = null,
    @SerialName("settled_count") val settledCount: Long = 0L,
    @SerialName("last_settled_at") val lastSettledAt: Long? = null,
    /** When the projects of the last 14 days were settled. */
    @SerialName("recent_settled_notches") val recentSettledNotches: List<Long> = emptyList(),
    @SerialName("private_to_nova") val privateToNova: Boolean = false,
    val projects: List<MapProject> = emptyList(),
    @SerialName("parked_projects") val parkedProjects: List<MapProject> = emptyList(),
)

@Serializable
enum class AttentionKind {
    @SerialName("approval") APPROVAL,
    @SerialName("cli_approval") CLI_APPROVAL,
    @SerialName("sign_in") SIGN_IN,
    @SerialName("question") QUESTION,
    @SerialName("secret") SECRET,
    @SerialName("link_computer") LINK_COMPUTER,
    @SerialName("check_failed") CHECK_FAILED,
    @SerialName("broken") BROKEN,
    UNKNOWN,
    ;

    /** A yes here lets something through, so nothing may be suggested or stand out. A kind this app does not know counts. */
    val letsThrough: Boolean get() = this != QUESTION && this != CHECK_FAILED && this != BROKEN

    /** It stopped, rather than waiting for a decision. */
    val stopped: Boolean get() = this == BROKEN || this == CHECK_FAILED
}

@Serializable
data class AttentionChoice(
    val id: String,
    val label: String = "",
    val description: String? = null,
    val recommended: Boolean = false,
)

/** An approval's question, exactly what a yes lets through, and the lines it would change. */
@Serializable
data class ApprovalAsk(
    val question: String = "",
    val exactly: String? = null,
    val change: String? = null,
)

@Serializable
data class AttentionItem(
    val kind: AttentionKind = AttentionKind.UNKNOWN,
    @SerialName("source_ref") val sourceRef: String,
    @SerialName("thread_id") val threadId: String,
    @SerialName("root_thread_id") val rootThreadId: String = threadId,
    @SerialName("profile_id") val profileId: String = "",
    @SerialName("project_title") val projectTitle: String = "",
    @SerialName("task_title") val taskTitle: String? = null,
    @SerialName("subagent_title") val subagentTitle: String? = null,
    @SerialName("tool_name") val toolName: String? = null,
    val question: String = "",
    val why: String? = null,
    val choices: List<AttentionChoice> = emptyList(),
    @SerialName("nova_suggestion") val novaSuggestion: String? = null,
    @SerialName("raised_at") val raisedAt: Long = 0L,
    /** Sibling tasks waiting behind it. */
    val blocks: Int = 0,
    @SerialName("seen_at") val seenAt: Long? = null,
    @SerialName("nudged_at") val nudgedAt: Long? = null,
    @SerialName("run_id") val runId: String? = null,
    @SerialName("question_field_id") val questionFieldId: String? = null,
    @SerialName("question_open") val questionOpen: Boolean = false,
    val approval: ApprovalAsk? = null,
)

/** [revision] has no default on purpose: an answer without one is not a map. */
@Serializable
data class MissionMap(
    val revision: Long,
    val profiles: List<MapProfile> = emptyList(),
    val attention: List<AttentionItem> = emptyList(),
    @SerialName("nova_thread_id") val novaThreadId: String? = null,
) {
    fun profile(profileId: String): MapProfile? = profiles.firstOrNull { it.profileId == profileId }

    /** The project [threadId] leads or is a task of, and whose it is. */
    fun locate(threadId: String): Pair<MapProfile, MapProject>? {
        for (profile in profiles) {
            for (project in profile.projects + profile.parkedProjects) {
                if (project.projectId == threadId || project.leadThreadId == threadId ||
                    project.tasks.any { it.threadId == threadId }
                ) return profile to project
            }
        }
        return null
    }

    /** The map with what threads are doing right now, from the event stream. An older word than the one held is dropped. */
    fun withVerbs(verbs: List<MissionLiveVerb>): MissionMap {
        if (verbs.isEmpty()) return this
        val byThread = verbs.associateBy { it.threadId }
        return copy(
            profiles = profiles.map { profile ->
                if (profile.projects.none { p -> p.leadThreadId in byThread || p.tasks.any { it.threadId in byThread } }) {
                    return@map profile
                }
                profile.copy(
                    projects = profile.projects.map { p ->
                        val own = byThread[p.leadThreadId]?.takeIf { it.activitySeq >= p.activitySeq }
                        val tasks = if (p.tasks.none { it.threadId in byThread }) p.tasks else p.tasks.map { t ->
                            val verb = byThread[t.threadId]?.takeIf { it.activitySeq >= t.activitySeq }
                            if (verb == null) t
                            else t.copy(liveVerb = verb.verb, plan = verb.plan, pulse = verb.pulse, activitySeq = verb.activitySeq)
                        }
                        if (own == null) p.copy(tasks = tasks)
                        else p.copy(liveVerb = own.verb, plan = own.plan, pulse = own.pulse, activitySeq = own.activitySeq, tasks = tasks)
                    },
                )
            },
        )
    }
}

@Serializable
enum class MissionHintKind {
    @SerialName("structure") STRUCTURE,
    @SerialName("attention") ATTENTION,
    @SerialName("outcome") OUTCOME,
    @SerialName("activity") ACTIVITY,
    @SerialName("present") PRESENT,
    UNKNOWN,
}

@Serializable
data class MissionLiveVerb(
    @SerialName("thread_id") val threadId: String,
    val verb: String = "",
    @SerialName("activity_seq") val activitySeq: Long = 0L,
    val plan: WorkPlan? = null,
    val pulse: WorkPulse? = null,
)

@Serializable
enum class MissionPresentAction {
    @SerialName("fly_to_profile") FLY_TO_PROFILE,
    @SerialName("fly_to_project") FLY_TO_PROJECT,
    @SerialName("open_sheet") OPEN_SHEET,
    @SerialName("surface_decision") SURFACE_DECISION,
    @SerialName("confirm_start") CONFIRM_START,
    @SerialName("open_history") OPEN_HISTORY,
    @SerialName("catch_up") CATCH_UP,
    @SerialName("open_place") OPEN_PLACE,
    @SerialName("hold_words") HOLD_WORDS,
    @SerialName("hold_start") HOLD_START,
    @SerialName("open_file") OPEN_FILE,
    @SerialName("open_change") OPEN_CHANGE,
    UNKNOWN,
}

@Serializable
enum class MissionPlace {
    @SerialName("activity") ACTIVITY,
    @SerialName("agents") AGENTS,
    @SerialName("browser") BROWSER,
    @SerialName("routines") ROUTINES,
    @SerialName("computers") COMPUTERS,
    UNKNOWN,
}

/** A project Nova proposes. [computer] is set when it is for a linked computer. */
@Serializable
data class MissionPendingStart(
    @SerialName("profile_id") val profileId: String,
    val prompt: String = "",
    val goal: String? = null,
    val computer: String? = null,
)

/** Where Nova asks the app to go, or what to confirm. */
@Serializable
data class MissionPresentDirective(
    val action: MissionPresentAction = MissionPresentAction.UNKNOWN,
    @SerialName("profile_id") val profileId: String? = null,
    @SerialName("thread_id") val threadId: String? = null,
    @SerialName("attention_ref") val attentionRef: String? = null,
    @SerialName("nova_suggestion") val novaSuggestion: String? = null,
    @SerialName("pending_start") val pendingStart: MissionPendingStart? = null,
    val message: String? = null,
    val place: MissionPlace? = null,
    val file: String? = null,
)

@Serializable
data class MissionHintEvent(
    val revision: Long = 0L,
    /** The first revision it stands for, where several went out as one. */
    val from: Long? = null,
    val kind: MissionHintKind = MissionHintKind.UNKNOWN,
    @SerialName("thread_ids") val threadIds: List<String> = emptyList(),
    @SerialName("live_verb") val liveVerb: MissionLiveVerb? = null,
    val also: List<MissionLiveVerb> = emptyList(),
    val present: MissionPresentDirective? = null,
) {
    /** The newest last. */
    val verbs: List<MissionLiveVerb> get() = also + listOfNotNull(liveVerb)

    /** Something came between [have] and this that nobody told of. */
    fun skips(have: Long): Boolean = have > 0 && (from ?: revision) > have + 1
}

@Serializable
data class MissionLedgerRow(
    @SerialName("thread_id") val threadId: String,
    @SerialName("profile_id") val profileId: String = "",
    val title: String = "",
    @SerialName("goal_objective") val goalObjective: String? = null,
    val outcome: String? = null,
    @SerialName("outcome_source") val outcomeSource: OutcomeSource? = null,
    val made: List<MadeFile> = emptyList(),
    val changed: CodeChange? = null,
    @SerialName("settled_at") val settledAt: Long = 0L,
    @SerialName("last_activity_at") val lastActivityAt: Long = 0L,
    @SerialName("task_count") val taskCount: Int = 0,
)

@Serializable
data class MissionLedgerPage(
    val rows: List<MissionLedgerRow> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("total_count") val totalCount: Long = 0L,
)

@Serializable
enum class MissionOrigin {
    @SerialName("person") PERSON,
    @SerialName("nova") NOVA,
}

@Serializable
data class MissionStartRequest(
    @SerialName("profile_id") val profileId: String,
    val prompt: String,
    val goal: String? = null,
    val origin: MissionOrigin = MissionOrigin.PERSON,
    val confirmed: Boolean = false,
    @SerialName("client_action_id") val clientActionId: String? = null,
)

@Serializable
data class MissionStartResponse(
    @SerialName("thread_id") val threadId: String? = null,
    @SerialName("profile_id") val profileId: String = "",
    @SerialName("needs_confirmation") val needsConfirmation: Boolean = false,
    @SerialName("confirmation_reason") val confirmationReason: String? = null,
)

/** What the person has before them as they turn to Nova; neither is the whole garden. */
data class GardenPlace(val profileId: String? = null, val threadId: String? = null)

@Serializable
data class MissionNovaThread(
    @SerialName("thread_id") val threadId: String,
    @SerialName("profile_id") val profileId: String = "",
)

/** One change to the mission, sent to the computer whose map it was made on. */
sealed interface MissionChange {
    data class MarkRead(val threadId: String) : MissionChange
    data class Settle(val threadIds: List<String>, val settle: Boolean) : MissionChange
    data class Keep(val threadId: String, val keep: Boolean) : MissionChange
    data class Seen(val kind: AttentionKind, val sourceRef: String) : MissionChange

    /** A word that holds for all work of a profile. */
    data class HoldWord(val profileId: String, val text: String) : MissionChange

    /** Takes a [MissionDate] or [HeldWord] away, by its id. */
    data class Drop(val id: String) : MissionChange
    data class Say(val threadId: String, val text: String, val clientActionId: String) : MissionChange
}

/** An answer to an [AttentionItem]. Each goes to the gate's own route, so the first answer wins everywhere. */
sealed interface AttentionReply : MissionChange {
    data class Gate(
        val threadId: String,
        val runId: String,
        val gateRef: String,
        val approve: Boolean,
        val always: Boolean = false,
    ) : AttentionReply

    /** [asChoice]: the words stand where a pick would. */
    data class Answer(
        val threadId: String,
        val runId: String,
        val callId: String,
        val fieldId: String,
        val value: String,
        val asChoice: Boolean,
    ) : AttentionReply {
        /** A coding agent's question is a gate already; a native one is an external tool's call. */
        val gateRef: String get() = if (callId.startsWith("gate:")) callId else "gate:external_tool-$callId"
    }

    data class DeclineRequest(val requestId: String) : AttentionReply
    data class RunCheck(val threadId: String, val revision: Long) : AttentionReply

    /** Without a run to retry (a restart cut it) the thread goes on by a message. */
    data class Continue(val threadId: String, val runId: String?) : AttentionReply
}

/** What choosing [choiceId] sends, or null when it needs the whole conversation. */
fun AttentionItem.replyFor(choiceId: String): AttentionReply? {
    fun gate(approve: Boolean, always: Boolean = false): AttentionReply? {
        // Nobody should allow what they cannot see: without the request itself its conversation has it.
        if (approval == null && toolName == null && kind != AttentionKind.SIGN_IN) return null
        return runId?.let { AttentionReply.Gate(threadId, it, sourceRef, approve, always) }
    }
    if (choices.none { it.id == choiceId }) return null
    return when (kind) {
        AttentionKind.APPROVAL, AttentionKind.CLI_APPROVAL -> when (choiceId) {
            "approve_once", "allow" -> gate(true)
            "always_allow" -> gate(true, always = true)
            "deny" -> gate(false)
            else -> null
        }
        AttentionKind.SIGN_IN -> if (choiceId == "deny") gate(false) else null
        AttentionKind.SECRET, AttentionKind.LINK_COMPUTER ->
            if (choiceId == "decline") AttentionReply.DeclineRequest(sourceRef) else null
        AttentionKind.CHECK_FAILED -> if (choiceId != "retry_check") null else {
            // `goal:<thread>:<revision>`: the check the person was shown.
            sourceRef.substringAfterLast(':').toLongOrNull()?.let { AttentionReply.RunCheck(threadId, it) }
        }
        AttentionKind.BROKEN -> if (choiceId == "continue") AttentionReply.Continue(threadId, runId) else null
        AttentionKind.QUESTION -> {
            val run = runId
            val field = questionFieldId
            val choice = choices.first { it.id == choiceId }
            if (run == null || field == null || choiceId == "open_sheet") null
            else AttentionReply.Answer(threadId, run, sourceRef, field, choice.label, asChoice = true)
        }
        AttentionKind.UNKNOWN -> null
    }
}

/** Whether it can be answered from here in the person's own words. */
val AttentionItem.takesWords: Boolean
    get() = kind == AttentionKind.QUESTION && questionOpen && runId != null && questionFieldId != null

fun AttentionItem.replyInWords(words: String): AttentionReply? {
    val said = words.trim()
    if (!takesWords || said.isEmpty()) return null
    return AttentionReply.Answer(threadId, runId!!, sourceRef, questionFieldId!!, said, asChoice = choices.isNotEmpty())
}

/** Whether the phone can settle this question; a form of several questions needs the computer. */
val AttentionItem.isAnswerable: Boolean
    get() = takesWords || choices.any { replyFor(it.id) != null }

enum class MissionSupport {
    /** Not asked yet, or it did not answer. */
    UNKNOWN,
    SUPPORTED,

    /** The computer runs a ZLO from before Mission Control. */
    UNSUPPORTED,
}

/** What the phone knows of the active computer's mission. */
data class MissionSnapshot(
    val environmentId: String? = null,
    val support: MissionSupport = MissionSupport.UNKNOWN,
    val map: MissionMap? = null,
    /** False while [map] is only what was kept from before: nothing may be answered on it. */
    val fresh: Boolean = false,
    val error: String? = null,
)

/** One [directive] Nova sent; [id] tells two equal ones apart. */
data class NovaDirective(
    val id: Long,
    val environmentId: String,
    val directive: MissionPresentDirective,
    val matchingProjectId: String? = null,
) {
    /** Another client can accept the same proposal. The gateway assigns no shared proposal id,
     * so offer a link only for a newly appearing project with the exact goal in this profile. */
    fun reconcile(before: MissionMap, after: MissionMap): NovaDirective {
        if (matchingProjectId != null || directive.action != MissionPresentAction.CONFIRM_START) return this
        val start = directive.pendingStart ?: return this
        if (start.computer != null && start.computer != environmentId) return this
        val old = before.profile(start.profileId) ?: return this
        val now = after.profile(start.profileId) ?: return this
        val goal = start.goal?.trim()?.takeIf { it.isNotEmpty() } ?: start.prompt.trim()
        val match = now.projects.firstOrNull { project ->
            project.goal?.objective == goal && old.projects.none { it.projectId == project.projectId } &&
                old.parkedProjects.none { it.projectId == project.projectId }
        } ?: return this
        return copy(matchingProjectId = match.projectId)
    }
}
