package com.zlo.mobile.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionModelsTest {
    private fun map(json: String) = ZloJson.instance.decodeFromString(MissionMap.serializer(), json)

    private fun item(kind: AttentionKind, vararg choices: String, ref: String = "gate:1", run: String? = "run-1", field: String? = null, open: Boolean = false, tool: String? = "shell") =
        AttentionItem(kind = kind, sourceRef = ref, threadId = "t", choices = choices.map { AttentionChoice(it, "Label $it") },
            runId = run, questionFieldId = field, questionOpen = open, toolName = tool)

    @Test
    fun `reads a map, and what a newer computer adds does not break it`() {
        val m = map(
            """{"revision":7,"nova_thread_id":"nova","profiles":[{"profile_id":"dev","display_name":"Dev","settled_count":3,
            "recent_settled_notches":[1,2],"future":{"x":1},"standing":{"text":"Good","next":["Ship"],"written_at":4},
            "dates":[{"date_id":"d1","day":"2027-01-14","what":"Demo"}],
            "projects":[{"project_id":"p","lead_thread_id":"p","title":"Release","state":"complete_unread","outcome":"Done",
              "outcome_source":"from_the_future","last_activity_at":9,"engine":{"runtime_id":"codex"},"changed":{"files":2,"added":5,"removed":1},
              "plan":{"done":1,"total":3,"steps":[{"what":"a","status":"in_progress"}]},
              "tasks":[{"thread_id":"c","title":"Child","state":"levitating","last_activity_at":8,"engine":{"runtime_id":"codex"}}]}]}],
            "attention":[{"kind":"telepathy","source_ref":"x","thread_id":"c","root_thread_id":"p","profile_id":"dev","project_title":"Release",
              "question":"?","raised_at":1,"blocks":2}]}""",
        )
        val project = m.profiles.single().projects.single()
        assertEquals(MapProjectState.COMPLETE_UNREAD, project.state)
        assertNull(project.outcomeSource)
        assertEquals(MapTaskState.UNKNOWN, project.tasks.single().state)
        assertEquals(PlanStepStatus.IN_PROGRESS, project.plan!!.steps.single().status)
        assertEquals(AttentionKind.UNKNOWN, m.attention.single().kind)
        assertTrue("an unknown kind lets something through", m.attention.single().kind.letsThrough)
        assertEquals("p", m.locate("c")!!.second.projectId)
    }

    @Test
    fun `another answer is not mistaken for an empty map`() {
        assertTrue(runCatching { map("""{"environment_id":"e","label":"Studio"}""") }.isFailure)
    }

    @Test
    fun `an approval sends exactly the gate it shows`() {
        val a = item(AttentionKind.APPROVAL, "approve_once", "always_allow", "deny")
        assertEquals(AttentionReply.Gate("t", "run-1", "gate:1", approve = true), a.replyFor("approve_once"))
        assertEquals(AttentionReply.Gate("t", "run-1", "gate:1", approve = true, always = true), a.replyFor("always_allow"))
        assertEquals(AttentionReply.Gate("t", "run-1", "gate:1", approve = false), a.replyFor("deny"))
        // A choice the computer did not offer is never made up, nor one for a request that can't be shown.
        assertNull(item(AttentionKind.CLI_APPROVAL, "allow", "deny").replyFor("always_allow"))
        assertNull(item(AttentionKind.APPROVAL, "approve_once", tool = null).replyFor("approve_once"))
        assertNull(item(AttentionKind.APPROVAL, "approve_once", run = null).replyFor("approve_once"))
    }

    @Test
    fun `questions answer with the option's label or the person's words`() {
        val q = item(AttentionKind.QUESTION, "a", "b", ref = "call-9", field = "q1", open = true)
        val reply = q.replyFor("b") as AttentionReply.Answer
        assertEquals("Label b", reply.value)
        assertEquals("gate:external_tool-call-9", reply.gateRef)
        assertTrue((q.replyInWords(" neither ") as AttentionReply.Answer).let { it.asChoice && it.value == "neither" })
        val text = item(AttentionKind.QUESTION, ref = "gate:cli", field = "q1", open = true)
        assertEquals(false, (text.replyInWords("hi") as AttentionReply.Answer).asChoice)
        assertEquals("gate:cli", (text.replyInWords("hi") as AttentionReply.Answer).gateRef)
        assertNull(q.replyInWords("  "))
        // A form of several questions names no field: only the whole form answers it.
        val form = item(AttentionKind.QUESTION, "a", "b")
        assertNull(form.replyFor("a"))
        assertFalse(form.isAnswerable)
    }

    @Test
    fun `the other kinds`() {
        assertEquals(AttentionReply.RunCheck("t", 12), item(AttentionKind.CHECK_FAILED, "retry_check", "open_sheet", ref = "goal:t:12").replyFor("retry_check"))
        assertNull(item(AttentionKind.CHECK_FAILED, "retry_check", ref = "goal:t:x").replyFor("retry_check"))
        assertEquals(AttentionReply.Continue("t", null), item(AttentionKind.BROKEN, "continue", "open_sheet", run = null).replyFor("continue"))
        assertEquals(AttentionReply.DeclineRequest("r"), item(AttentionKind.SECRET, "open_sheet", "decline", ref = "r").replyFor("decline"))
        assertNull(item(AttentionKind.SECRET, "open_sheet", "decline").replyFor("open_sheet"))
        assertNull(item(AttentionKind.SIGN_IN, "open_sign_in", "deny").replyFor("open_sign_in"))
        assertNull(item(AttentionKind.UNKNOWN, "yes").replyFor("yes"))
    }

    @Test
    fun `live words land on their thread, and an older one is dropped`() {
        val m = MissionMap(1, listOf(MapProfile("dev", projects = listOf(
            MapProject("p", activitySeq = 5, liveVerb = "Reading", tasks = listOf(MapTask("c", activitySeq = 2, plan = WorkPlan(1, 2))))))))
        val next = m.withVerbs(listOf(MissionLiveVerb("p", "Old", 4), MissionLiveVerb("c", "Testing", 3), MissionLiveVerb("gone", "x", 9)))
        val p = next.profiles.single().projects.single()
        assertEquals("Reading", p.liveVerb)
        assertEquals("Testing", p.tasks.single().liveVerb)
        assertNull("it has no plan any more", p.tasks.single().plan)
    }

    @Test
    fun `a hint knows what it skipped`() {
        assertFalse(MissionHintEvent(revision = 5).skips(0))
        assertFalse(MissionHintEvent(revision = 5).skips(4))
        assertTrue(MissionHintEvent(revision = 7).skips(4))
        assertFalse(MissionHintEvent(revision = 7, from = 5).skips(4))
    }
}
