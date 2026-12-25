package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.ATTACHMENTS_ONLY_CONTENT
import com.zlo.mobile.core.model.DraftStore
import com.zlo.mobile.core.model.MissionStartRequest
import com.zlo.mobile.core.model.MissionSupport
import com.zlo.mobile.core.model.NewThreadDraft
import com.zlo.mobile.core.model.ProductInboundAttachment
import com.zlo.mobile.core.model.ThreadGoalSetRequest
import com.zlo.mobile.core.model.ZloRepository
import kotlinx.coroutines.CancellationException
import java.util.UUID

enum class SagaStep(val label: String) {
    SAVE_DRAFT("Saving draft"),
    CREATE_THREAD("Creating thread"),
    START_PROJECT("Starting project"),
    SET_ROUTE("Setting model"),
    CREATE_WORKTREE("Creating worktree"),
    SET_GOAL("Setting goal"),
    SEND_MESSAGE("Sending prompt"),
    CLEAR_DRAFT("Finishing"),
}

sealed interface NewThreadSagaResult {
    data class Success(val threadId: String) : NewThreadSagaResult

    /**
     * [draft] is the latest persisted draft. Pass it back to [NewThreadSaga.run] to
     * retry: it keeps the same `clientActionId` and `createdThreadId`.
     */
    data class Failed(
        val step: SagaStep,
        val message: String,
        val draft: NewThreadDraft,
    ) : NewThreadSagaResult
}

/**
 * Mission Control starts a project in one call (thread, goal, what the profile knows, first
 * words), under one id. It takes neither a model, a worktree nor files: a draft with any of
 * those goes step by step, and the thread it makes is a project all the same.
 */
private fun NewThreadDraft.startsAsProject(attachments: List<ProductInboundAttachment>): Boolean =
    createdThreadId == null && provider == null && model == null && effort == null && !useWorktree &&
        attachments.isEmpty() && prompt.isNotBlank()

/**
 * Creates a thread and sends its first prompt so that a failure part way through
 * never duplicates the thread or leaves an empty one behind:
 *
 * 1. Persist the draft with a stable `clientActionId`.
 * 2. `createProfileThread`, skipped when the draft already has `createdThreadId`.
 * 3. Save `createdThreadId`, then apply route / worktree / goal. A step that has
 *    already succeeded for this thread isn't repeated on retry.
 * 4. `sendMessage` with the same `clientActionId`, so the server can dedupe.
 * 5. Clear the draft.
 *
 * Keep one instance per composer so in-memory step progress survives retries.
 * After process death only the persisted draft remains: the thread is still reused,
 * and route/worktree/goal are re-applied (route and goal are idempotent upserts).
 */
class NewThreadSaga(
    private val repository: ZloRepository,
    private val drafts: DraftStore,
    private val newActionId: () -> String = { "mobile-${UUID.randomUUID()}" },
) {
    private val completed = HashMap<String, MutableSet<SagaStep>>()

    /** Steps already done for [threadId] in this session. Visible for tests. */
    fun completedSteps(threadId: String): Set<SagaStep> = completed[threadId].orEmpty()

    suspend fun run(
        input: NewThreadDraft,
        attachments: List<ProductInboundAttachment> = emptyList(),
        onStep: (SagaStep) -> Unit = {},
    ): NewThreadSagaResult {
        var draft = if (input.clientActionId.isBlank()) input.copy(clientActionId = newActionId()) else input
        var step = SagaStep.SAVE_DRAFT
        try {
            onStep(step)
            drafts.saveDraft(draft)

            val mission = repository.missionState.value
            val computer = mission.environmentId
            if (mission.support == MissionSupport.SUPPORTED && computer != null && draft.startsAsProject(attachments)) {
                step = SagaStep.START_PROJECT
                onStep(step)
                val started = repository.startMission(
                    computer,
                    MissionStartRequest(
                        profileId = draft.profileId,
                        prompt = draft.prompt.trim(),
                        goal = draft.goalObjective.trim().ifEmpty { null },
                        clientActionId = draft.clientActionId,
                    ),
                ).getOrThrow()
                val threadId = started.threadId ?: error(started.confirmationReason ?: "The computer didn't start it")
                step = SagaStep.CLEAR_DRAFT
                onStep(step)
                drafts.clearDraft()
                return NewThreadSagaResult.Success(threadId)
            }

            step = SagaStep.CREATE_THREAD

            onStep(step)
            val existingThreadId = draft.createdThreadId
            val threadId = if (existingThreadId != null) {
                existingThreadId
            } else {
                val created = repository.createProfileThread(draft.profileId, draft.clientActionId).getOrThrow()
                draft = draft.copy(createdThreadId = created.threadId)
                drafts.saveDraft(draft)
                created.threadId
            }
            val done = completed.getOrPut(threadId) { HashSet() }

            if (draft.provider != null || draft.model != null || draft.effort != null) {
                step = SagaStep.SET_ROUTE
                onStep(step)
                if (step !in done) {
                    repository.setThreadRoute(threadId, draft.provider, draft.model, draft.effort).getOrThrow()
                    done += step
                }
            }
            if (draft.useWorktree) {
                step = SagaStep.CREATE_WORKTREE
                onStep(step)
                if (step !in done) {
                    val wt = repository.createWorktree(threadId).getOrThrow()
                    if (!wt.ok) error(wt.message ?: wt.error ?: "Worktree could not be created")
                    done += step
                }
            }
            if (draft.goalObjective.isNotBlank()) {
                step = SagaStep.SET_GOAL
                onStep(step)
                if (step !in done) {
                    repository.setThreadGoal(
                        ThreadGoalSetRequest(threadId = threadId, objective = draft.goalObjective.trim()),
                    ).getOrThrow()
                    done += step
                }
            }

            val prompt = draft.prompt.trim()
            if (prompt.isNotEmpty() || attachments.isNotEmpty()) {
                step = SagaStep.SEND_MESSAGE
                onStep(step)
                if (step !in done) {
                    repository.sendMessage(
                        threadId = threadId,
                        content = prompt.ifEmpty { ATTACHMENTS_ONLY_CONTENT },
                        attachments = attachments,
                        clientActionId = draft.clientActionId,
                    ).getOrThrow()
                    done += step
                }
            }

            step = SagaStep.CLEAR_DRAFT

            onStep(step)
            drafts.clearDraft()
            completed.remove(threadId)
            return NewThreadSagaResult.Success(threadId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return NewThreadSagaResult.Failed(
                step = step,
                message = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "Unknown error",
                draft = draft,
            )
        }
    }
}
