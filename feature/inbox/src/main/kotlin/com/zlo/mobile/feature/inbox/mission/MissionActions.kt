package com.zlo.mobile.feature.inbox.mission

import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.MapProject
import com.zlo.mobile.core.model.MissionChange
import com.zlo.mobile.core.model.MissionOrigin
import com.zlo.mobile.core.model.MissionStartRequest
import com.zlo.mobile.core.model.ZloRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Something to say at the foot of the screen; [undo] takes it back on the computer it was done on. */
data class MissionMessage(val text: String, val isError: Boolean = false, val environmentId: String? = null, val undo: MissionChange? = null)

/**
 * What the person does to the mission. A change shows at once: what was answered or settled is
 * [hidden] while it is on its way, and comes back, with the reason, when it did not get through.
 * Everything is sent to the computer whose map the person had before them.
 */
class MissionActions(private val scope: CoroutineScope, private val repository: ZloRepository) {
    private val _hidden = MutableStateFlow<Set<String>>(emptySet())

    /** Source refs of decisions and ids of projects that are out of sight. */
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private val _messages = Channel<MissionMessage>(Channel.BUFFERED)
    val messages: Flow<MissionMessage> = _messages.receiveAsFlow()

    private val seen = HashSet<String>()
    private val sayIds = HashMap<Pair<String, String>, String>()

    private val here: String? get() = repository.missionState.value.environmentId

    fun answer(item: AttentionItem, reply: AttentionReply) {
        // Two presses are one answer.
        if (item.sourceRef in _hidden.value) return
        send(reply, hide = item.sourceRef, failed = "Your answer didn't get through")
    }

    fun settle(project: MapProject) = send(
        MissionChange.Settle(listOf(project.projectId), settle = true),
        hide = project.projectId,
        done = "Settled “${project.displayTitle.take(40)}”",
        undo = MissionChange.Settle(listOf(project.projectId), settle = false),
        failed = "“${project.displayTitle.take(40)}” was not settled",
    )

    fun bringBack(threadId: String, title: String) = send(
        MissionChange.Settle(listOf(threadId), settle = false),
        done = "“${title.take(40)}” is back in the garden",
        undo = MissionChange.Settle(listOf(threadId), settle = true),
        failed = "“${title.take(40)}” could not be brought back",
    )

    fun markRead(projectId: String) = send(MissionChange.MarkRead(projectId), failed = "It could not be marked read")

    fun keep(project: MapProject) = send(
        MissionChange.Keep(project.leadThreadId, !project.keep),
        done = if (project.keep) "It may settle by itself again" else "Kept in the garden",
        failed = "That didn't go through",
    )

    fun drop(id: String, what: String) = send(MissionChange.Drop(id), hide = id, done = "Removed “${what.take(40)}”", failed = "It could not be removed")

    fun holdWord(profileId: String, text: String) =
        send(MissionChange.HoldWord(profileId, text.trim()), done = "This holds from now on", failed = "It could not be kept")

    fun undo(message: MissionMessage) {
        val change = message.undo ?: return
        send(change, failed = "It could not be undone", on = message.environmentId)
    }

    /** Tells the computer the person has it before them, so that Nova need not nudge. Once each, and silently. */
    fun saw(items: List<AttentionItem>) {
        val on = here ?: return
        val fresh = items.filter { it.seenAt == null && seen.add("$on ${it.sourceRef}") }
        if (fresh.isEmpty()) return
        scope.launch { fresh.forEach { repository.changeMission(on, MissionChange.Seen(it.kind, it.sourceRef)) } }
    }

    /** Sends [text] into a thread. Sent again after a failure it is the same message, never a second one. */
    suspend fun say(environmentId: String, threadId: String, text: String): Boolean {
        val words = text.trim()
        val key = threadId to words
        val id = sayIds.getOrPut(key) { "mobile-${UUID.randomUUID()}" }
        return withContext(NonCancellable) { repository.changeMission(environmentId, MissionChange.Say(threadId, words, id)) }
            .onSuccess { sayIds.remove(key) }
            .onFailure { tell("Your words didn't get through", it) }
            .isSuccess
    }

    /** Nova's conversation, told what the person has before them. */
    fun askNova(place: GardenPlace, open: (String) -> Unit) {
        val on = here ?: return
        scope.launch {
            repository.novaThread(on, place).fold({ open(it.threadId) }, { tell("Nova could not be reached", it) })
        }
    }

    fun confirmStart(environmentId: String, start: NovaCue.Start, actionId: String, done: (Boolean) -> Unit) {
        scope.launch {
            val result = withContext(NonCancellable) {
                repository.startMission(environmentId, MissionStartRequest(start.profileId, start.prompt, start.goal,
                    MissionOrigin.NOVA, confirmed = true, clientActionId = actionId))
            }
            result.fold(
                { _messages.trySend(MissionMessage("${start.profileName} is starting on it")) },
                { tell("It could not be started", it) },
            )
            done(result.isSuccess)
        }
    }

    private fun tell(what: String, why: Throwable) {
        _messages.trySend(MissionMessage("$what: ${why.message?.takeIf { it.isNotBlank() } ?: "network error"}", isError = true))
    }

    private fun send(
        change: MissionChange,
        failed: String,
        hide: String? = null,
        done: String? = null,
        undo: MissionChange? = null,
        on: String? = here,
    ) {
        if (on == null) return
        if (hide != null) _hidden.update { it + hide }
        scope.launch {
            try {
                // Leaving the screen must not cancel what the person already saw happen.
                val result = withContext(NonCancellable) { repository.changeMission(on, change) }
                result.fold(
                    {
                        if (done != null) _messages.trySend(MissionMessage(done, environmentId = on, undo = undo))
                        // The computer may still list for a moment what it has taken in.
                        if (hide != null && lists(hide)) {
                            delay(LINGERS_MS)
                            repository.refreshMission()
                        }
                    },
                    {
                        tell(failed, it)
                        // Answered elsewhere, or asked differently by now: what stands comes back.
                        repository.refreshMission()
                    },
                )
            } finally {
                if (hide != null) _hidden.update { it - hide }
            }
        }
    }

    private fun lists(id: String): Boolean {
        val map = repository.missionState.value.map ?: return false
        return map.attention.any { it.sourceRef == id } || map.profiles.any { p ->
            p.projects.any { it.projectId == id } || p.dates.any { it.dateId == id } || p.holds.any { it.id == id }
        }
    }

    private companion object {
        const val LINGERS_MS = 2_500L
    }
}
