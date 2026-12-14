package com.zlo.mobile

import com.zlo.mobile.core.model.*

/** A complete patch per file and one nested task so the inspector exercises both layouts. */
internal class InspectorFixture(private val base: FakeAppContainer) : AppContainer by base {
    override val repository = object : ZloRepository by base.repository {
        override suspend fun getThreadTasks(threadId: String) = base.repository.getThreadTasks(threadId).map { response ->
            val tasks = response.tasks.mapIndexed { index, task ->
                if (index == 0) task.copy(title = "Reconnect after a network change",
                    progress = task.progress?.copy(latestOutput = "Checking the timeout when Wi-Fi drops."))
                else task.copy(title = "Group inbox threads by computer",
                    progress = task.progress?.copy(latestOutput = "Checking how long computer names wrap."))
            }
            response.copy(tasks = tasks + TaskView(taskId = "layout", parentThreadId = "th-child-inbox",
                provider = "codex", model = "gpt-5.5", title = "Review the narrow layout",
                status = TaskStatus.COMPLETED, durationSeconds = 32.0, summary = "All three phone sizes passed."))
        }

        override suspend fun getGitDiff(threadId: String, scope: GitDiffScope, path: String?) =
            base.repository.getGitStatus(threadId).map { status ->
                GitPatchView(buildString {
                    status.changes.filter { path == null || it.path == path }.forEachIndexed { index, file ->
                        val added = 4 + index * 7
                        val removed = if (file.isUntracked) 0 else index + 2
                        appendLine("diff --git a/${file.path} b/${file.path}")
                        appendLine("--- a/${file.path}")
                        appendLine("+++ b/${file.path}")
                        appendLine("@@ -1,$removed +1,$added @@")
                        repeat(removed) { appendLine("-    retry($it)") }
                        repeat(added) { appendLine("+    scheduleRetry($it)") }
                    }
                })
            }
    }
}
