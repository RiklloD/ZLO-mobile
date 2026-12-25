package com.zlo.mobile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import com.zlo.mobile.core.model.*
import com.zlo.mobile.core.ui.theme.ZloMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Mission Control through the app's own root: each scene presses what a person would, then draws what is there. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MissionScreens {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val container = missionContainer()
    private val repo get() = container.repository

    private fun scene(name: String, app: AppContainer = container, dark: Boolean = true, type: Float = 1f, link: String? = null, interact: () -> Unit = {}) {
        compose.activity.enableEdgeToEdge()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, type)) {
                ZloMobileTheme(dark) { Surface(Modifier.fillMaxSize()) { ZloAppRoot(app, link) {} } }
            }
        }
        settle()
        interact()
        settle()
        compose.runOnIdle {
            val root = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            WindowInspector.getGlobalWindowViews().forEach { view ->
                canvas.save()
                val origin = IntArray(2)
                view.getLocationOnScreen(origin)
                canvas.translate(origin[0].toFloat(), origin[1].toFloat())
                view.draw(canvas)
                canvas.restore()
            }
            val dir = File(checkNotNull(System.getProperty("screens.dir"))).apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(650)
        compose.waitForIdle()
    }

    /** The inbox is put in order off the main thread, which the test's clock doesn't wait for. */
    private fun await(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun press(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performClick()
        settle()
    }

    private fun tab(label: String) {
        compose.onNode(hasText(label) and isSelectable()).performClick()
        settle()
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        settle()
    }

    @Test fun garden() = scene("garden") {
        compose.onNodeWithText("2 wait on you", substring = true).assertExists()
        compose.onNodeWithContentDescription("3 waiting on you", useUnmergedTree = true).assertExists()
    }

    @Test fun gardenLight() = scene("garden-light", dark = false)

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun gardenSmall() = scene("garden-small", type = 1.3f)

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun deskSmall() = scene("desk-small", type = 1.3f) { tab("Desk") }

    @Test fun gardenLoading() {
        repo.mission.value = MissionSnapshot(repo.activeEnvironmentId.value)
        scene("garden-loading")
    }

    @Test fun gardenOffline() {
        repo.mission.value = MissionSnapshot(repo.activeEnvironmentId.value, error = "Could not reach Studio Mac. Check that it is awake and on your tailnet.")
        scene("garden-offline") {
            // What the phone kept is still a press away.
            press("Open the conversations kept on this phone")
            await("Synthesize literature review section 3")
            compose.onNodeWithContentDescription("Back").performClick()
        }
    }

    @Test fun gardenStale() {
        repo.mission.value = repo.mission.value.copy(fresh = false, error = "Could not reach Studio Mac.")
        scene("garden-stale") {
            tab("Desk")
            compose.onNodeWithText("Approve").assertIsNotEnabled()
        }
    }

    @Test fun gardenEmpty() = scene("garden-empty", missionContainer(MissionMap(1)))

    @Test fun olderComputer() = scene("older-computer", FakeAppContainer()) {
        compose.onNode(hasText("Garden") and isSelectable()).assertDoesNotExist()
        tab("Profiles")
        tab("Inbox")
        await("Needs you")
    }

    @Test fun anotherComputerIsOlder() = scene("switched-to-older") {
        tab("Desk")
        repo.mission.value = MissionSnapshot("env-fake-other", MissionSupport.UNSUPPORTED, fresh = true)
        settle()
        await("Needs you")
    }

    @Test fun desk() = scene("desk") { tab("Desk") }

    @Test fun deskLight() = scene("desk-light", dark = false) { tab("Desk") }

    @Test fun deskBelow() = scene("desk-below") {
        tab("Desk")
        scrollTo("Rewrite the pairing guide")
    }

    @Test fun deskAnswers() = scene("desk-answered") {
        tab("Desk")
        press("Approve")
        press("Android 8 and later")
        scrollTo("Retry")
        press("Retry")
        assertEquals(
            listOf(
                AttentionReply.Gate("th-child-net", "run-net", "gate:push", approve = true),
                AttentionReply.Answer("th-main-build", "run-1", "call-7", "q1", "Android 8 and later", asChoice = true),
                AttentionReply.Continue("th-failed-ci", null),
            ),
            repo.missionChanges.filterIsInstance<AttentionReply>(),
        )
        compose.onNodeWithText("Waiting on you").assertDoesNotExist()
        assertEquals(3, repo.missionChanges.filterIsInstance<MissionChange.Seen>().size)
    }

    @Test fun deskOwnWords() = scene("desk-own-words") {
        tab("Desk")
        scrollTo("Or in your own words")
        compose.onNodeWithText("Or in your own words").performTextInput("Only my own phone")
        settle()
        press("Answer")
        assertEquals("Only my own phone", (repo.missionChanges.last() as AttentionReply.Answer).value)
    }

    @Test fun projectWorking() = scene("project-working") { press("Build the ZLO Android app") }

    @Test fun projectDone() = scene("project-done") {
        press("Prepare the 1.4 release")
        // Read after a moment, and what it told before is still there.
        compose.mainClock.advanceTimeBy(1_500)
        settle()
        assertTrue(MissionChange.MarkRead("th-pinned-release") in repo.missionChanges)
        compose.onNodeWithText("The changelog covers all 38 changes since 1.3.").assertExists()
    }

    @Test fun projectGoesOn() = scene("project-goes-on") {
        press("Prepare the 1.4 release")
        scrollTo("Publish it")
        press("Publish it")
        compose.onNodeWithContentDescription("Send").performClick()
        settle()
        val said = repo.missionChanges.filterIsInstance<MissionChange.Say>().single()
        assertEquals("th-pinned-release" to "Publish it", said.threadId to said.text)
        compose.onNodeWithText("Go on with it").assertExists()
    }

    @Test fun projectSettles() = scene("project-settled") {
        press("Prepare the 1.4 release")
        scrollTo("Settle")
        press("Settle")
        assertTrue(MissionChange.Settle(listOf("th-pinned-release"), true) in repo.missionChanges)
        compose.onNodeWithText("Prepare the 1.4 release").assertDoesNotExist()
        compose.onNodeWithText("Undo").assertExists()
    }

    @Test fun planet() = scene("planet") { press("ZLO Mobile") }

    @Test fun planetBelow() = scene("planet-below") {
        press("ZLO Mobile")
        scrollTo("Something all its work should know")
    }

    @Test fun planetSuggestion() = scene("planet-start") {
        press("ZLO Mobile")
        press("Write the store listing")
        compose.onNodeWithText("New project").assertExists()
        compose.onNodeWithContentDescription("Send").performClick()
        settle()
        assertEquals("zlo-mobile" to "Write the store listing", repo.missionStarts.single().let { it.profileId to it.prompt })
    }

    @Test fun history() = scene("history") {
        tab("History")
        await("Prepare the 1.4 release")
    }

    @Test fun historySearch() = scene("history-search") {
        tab("History")
        compose.onNodeWithText("Search settled work").performTextInput("flaky")
        compose.mainClock.advanceTimeBy(500)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Draft the release notes for 1.2").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Bring Fix the flaky reconnect test back to the garden").performClick()
        settle()
        assertEquals(MissionChange.Settle(listOf("th-settled-flaky"), false), repo.missionChanges.last())
    }

    @Test fun novaProposes() = scene("nova-proposes") {
        repo.nova.value = NovaDirective(1, repo.activeEnvironmentId.value!!, MissionPresentDirective(MissionPresentAction.CONFIRM_START,
            pendingStart = MissionPendingStart("thesis", "Check every citation in chapter 3 against its source")))
        settle()
        compose.onNodeWithText("Nova would like to start this in Thesis").assertExists()
        assertTrue("nothing starts by itself", repo.missionStarts.isEmpty())
    }

    @Test fun novaConversation() = scene("nova-conversation") {
        press("Ask Nova")
        repo.nova.value = NovaDirective(2, repo.activeEnvironmentId.value!!, MissionPresentDirective(MissionPresentAction.OPEN_SHEET, threadId = "th-pinned-release"))
        settle()
        press("Open “Prepare the 1.4 release”")
        compose.onNodeWithText("What came of it").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    @Test fun allConversations() = scene("all-conversations") {
        compose.onNodeWithContentDescription("All conversations").performClick()
        settle()
        await("Settled")
    }
}
