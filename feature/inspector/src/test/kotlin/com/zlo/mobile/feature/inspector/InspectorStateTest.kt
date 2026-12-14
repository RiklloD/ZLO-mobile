package com.zlo.mobile.feature.inspector

import com.zlo.mobile.core.model.*
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class InspectorStateTest {
    @Test fun nestedTasksStayWithParentAndCyclesDoNotHideTasks() {
        val parent = TaskView("parent", childThreadId = "child")
        val child = TaskView("nested", parentThreadId = "child", status = TaskStatus.RUNNING)
        val cycle = TaskView("cycle", parentThreadId = "loop", childThreadId = "loop")
        assertEquals(listOf(parent to 0, child to 1, cycle to 0), taskTree(listOf(child, parent, cycle)))
    }

    @Test fun moveUsesNeighborAndEndOfQueueWithoutMovingSendingItems() = runBlocking {
        val requests = mutableListOf<Pair<String?, String?>>()
        val doc = QueueDoc(items = listOf(QueueItem("c", position = 3.0), QueueItem("b", position = 2.0),
            QueueItem("a", position = 1.0), QueueItem("sending", position = 0.0, status = "sending")))
        val repo = object : ZloRepository by FakeZloRepository() {
            override suspend fun getThreadQueue(threadId: String) = Result.success(doc)
            override suspend fun mutateQueue(threadId: String, action: String, itemId: String?, text: String?, beforeId: String?): Result<QueueDoc> {
                assertEquals("reorder", action)
                requests.add(itemId to beforeId)
                return Result.success(doc)
            }
        }
        val state = QueueState(repo, "thread", this) {}
        state.load()
        yield()
        state.move("a", up = true)
        state.move("a", up = false)
        yield()
        state.move("b", up = false)
        yield()
        state.move("c", up = true)
        yield()
        assertEquals(listOf("a" to "c", "b" to null, "c" to "b"), requests)
    }

    @Test fun countsUseOnlyCompletePatchesAndResetOnScopeChange() = runBlocking {
        val repo = object : ZloRepository by FakeZloRepository() {
            override suspend fun getGitDiff(threadId: String, scope: GitDiffScope, path: String?) =
                Result.success(GitPatchView("diff --git a/a b/a\n@@ -1 +1,2 @@\n-old\n+new\n+extra\n",
                    truncated = scope == GitDiffScope.STAGED))
        }
        val state = GitState(repo, "thread", this) {}
        state.load()
        while (coroutineContext.job.children.any()) coroutineContext.job.children.toList().forEach { it.join() }
        assertEquals(mapOf("a" to (2 to 1)), state.counts)
        state.selectScope(GitDiffScope.STAGED)
        coroutineContext.job.children.toList().forEach { it.join() }
        assertEquals(emptyMap<String, Pair<Int, Int>>(), state.counts)
    }
}
