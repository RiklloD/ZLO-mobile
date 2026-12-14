package com.zlo.mobile

import com.zlo.mobile.core.model.*
import kotlinx.coroutines.awaitCancellation

/** Keep screenshot-only transcripts out of the shipped demo inbox. */
internal fun threadFixture(id: String, base: FakeAppContainer): AppContainer {
    val fake = object : ZloRepository by base.repository {
        override suspend fun fetchTimeline(threadId: String, limit: Int, cursor: String?): Result<TimelinePage> {
            if (id == "loading") awaitCancellation()
            if (id == "error") return Result.failure(IllegalStateException("Check your connection and try again."))
            val messages = mutableListOf<TimelineMessage>()
            fun add(kind: MessageKind, text: String, note: Boolean = false) {
                val n = messages.size + 1
                messages += TimelineMessage("item-$n", n.toLong(), kind, MessageStatus.FINALIZED,
                    turnRunId = "review", content = text, commentary = note)
            }
            if (id != "empty") add(MessageKind.USER, "Compare startup times after the cache change.")
            if (id == "tools") {
                add(MessageKind.ASSISTANT, "I’ll compare both builds using the same emulator.", true)
                listOf("Startup.kt", "Cache.kt", "MainActivity.kt", "Benchmark.kt", "baseline.csv",
                    "candidate.csv", "summary.csv", "report.md").forEach { file ->
                    add(MessageKind.CAPABILITY_DISPLAY_PREVIEW,
                        """{"capability_id":"cli.read_file","input_summary":"$file","status":"completed","summary":"Read $file"}""")
                }
                add(MessageKind.ASSISTANT, "The median cold start dropped from 840 ms to 610 ms.")
            }
            if (id == "answer") add(MessageKind.ASSISTANT, """
                ## Startup is 27% faster

                The biggest gain came from moving the cache check off the main thread. Cold starts now take **610 ms** on the test phone.

                | Launch | Before | After |
                | :--- | ---: | ---: |
                | Cold | 840 ms | 610 ms |
                | Warm | 320 ms | 285 ms |
                | Hot | 110 ms | 108 ms |

                ### Before shipping

                1. Repeat the benchmark on a low-memory phone.
                2. Open the inbox with an expired cache and airplane mode enabled.
                3. Check that the first frame shows the saved threads.

                I left the raw measurements in `report.csv` so you can compare individual runs.
            """.trimIndent())
            val title = if (id == "empty") "New thread" else "Startup performance"
            return Result.success(TimelinePage(ThreadSummary(threadId, title = title), messages))
        }
    }
    return object : AppContainer by base { override val repository: ZloRepository = fake }
}
