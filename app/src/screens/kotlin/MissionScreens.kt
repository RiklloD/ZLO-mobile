package com.zlo.mobile

import android.app.Application
import com.zlo.mobile.core.ui.kit.Surface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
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

    @Test fun home() = scene("home") {
        await("Allow Bash to run this?")
        compose.onNodeWithContentDescription("3 waiting on you", useUnmergedTree = true).assertExists()
    }

    @Test fun homeLight() = scene("home-light", dark = false) { await("Allow Bash to run this?") }

    @Test fun homeBelow() = scene("home-below") {
        await("Allow Bash to run this?")
        scrollTo("Rewrite the pairing guide")
        compose.onNodeWithText("3 of 4", substring = true).assertExists()
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun homeSmall() = scene("home-small", type = 1.3f) { await("Allow Bash to run this?") }

    /** What the phone kept can be read, and nothing can be answered on it. */
    @Test fun homeStale() {
        repo.mission.value = repo.mission.value.copy(fresh = false, error = "Could not reach Studio Mac.")
        scene("home-stale") {
            await("Allow Bash to run this?")
            compose.onNodeWithText("Approve").assertIsNotEnabled()
        }
    }

    @Test fun olderComputer() = scene("older-computer", FakeAppContainer()) {
        await("Verify Tailscale pairing")
        compose.onNodeWithContentDescription("Ask Nova").assertDoesNotExist()
        tab("Profiles")
        tab("Inbox")
        await("Verify Tailscale pairing")
    }

    @Test fun answers() = scene("home-answered") {
        await("Allow Bash to run this?")
        press("Approve")
        // Three decisions: the next one opens as the first is gone.
        press("Android 8 and later")
        press("Retry")
        assertEquals(
            listOf(
                AttentionReply.Gate("th-child-net", "run-net", "gate:push", approve = true),
                AttentionReply.Answer("th-main-build", "run-1", "call-7", "q1", "Android 8 and later", asChoice = true),
                AttentionReply.Continue("th-failed-ci", null),
            ),
            repo.missionChanges.filterIsInstance<AttentionReply>(),
        )
        assertEquals(3, repo.missionChanges.filterIsInstance<MissionChange.Seen>().size)
    }

    @Test fun ownWords() = scene("home-own-words") {
        await("Which phones should the first version support?")
        press("Which phones should the first version support?")
        scrollTo("Or in your own words")
        compose.onNodeWithText("Or in your own words").performTextInput("Only my own phone")
        settle()
        compose.onNodeWithContentDescription("Answer").performClick()
        settle()
        assertEquals("Only my own phone", (repo.missionChanges.last() as AttentionReply.Answer).value)
    }

    @Test fun tasks() = scene("home-tasks") {
        await("Allow Bash to run this?")
        scrollTo("Rewrite the pairing guide")
        scrollTo("Build the ZLO Android app")
        compose.onNodeWithContentDescription("Show tasks", useUnmergedTree = true).performClick()
        settle()
        compose.onNodeWithText("Editing InboxHome.kt", substring = true).assertExists()
    }

    @Test fun settled() = scene("settled") {
        tab("Settled")
        await("A retry raced the old stream. It now waits for the close.")
    }

    /** A plain question is answered in its conversation too. */
    @Test fun questionInThread() = scene("project-thread") {
        await("Allow Bash to run this?")
        scrollTo("ZLO v1.3 release checklist & migration notes")
        press("ZLO v1.3 release checklist & migration notes")
        press("Publish it")
        compose.onNode(hasSetTextAction()).assertTextContains("Publish it")
    }

    @Test fun profiles() = scene("profiles-mission") {
        tab("Profiles")
        await("Pairing works; the screens come next.")
    }

    @Test fun profile() = scene("profile-mission") {
        tab("Profiles")
        await("Pairing works; the screens come next.")
        press("ZLO Mobile")
        await("Coming up")
    }

    @Test fun profileBelow() = scene("profile-mission-below") {
        tab("Profiles")
        await("Pairing works; the screens come next.")
        press("ZLO Mobile")
        await("Coming up")
        scrollTo("Something all its work should know")
    }

    @Test fun suggestion() = scene("profile-start") {
        tab("Profiles")
        await("Pairing works; the screens come next.")
        press("ZLO Mobile")
        await("Write the store listing")
        press("Write the store listing")
        compose.onNodeWithContentDescription("Send").performClick()
        settle()
        assertEquals("zlo-mobile" to "Write the store listing", repo.missionStarts.single().let { it.profileId to it.prompt })
    }

    @Test fun compose() = scene("start") {
        await("Allow Bash to run this?")
        compose.onNodeWithContentDescription("Start something").performClick()
        settle()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Compare the three QR decoders on an old phone")
        settle()
    }

    @Test fun toNova() = scene("start-nova") {
        await("Allow Bash to run this?")
        compose.onNodeWithContentDescription("Start something").performClick()
        settle()
        press("Nova")
        compose.onNodeWithText("Tell Nova. She knows whose it is.").assertExists()
    }

    @Test fun novaProposes() = scene("nova-proposes") {
        repo.nova.value = NovaDirective(1, repo.activeEnvironmentId.value!!, MissionPresentDirective(MissionPresentAction.CONFIRM_START,
            pendingStart = MissionPendingStart("thesis", "Check every citation in chapter 3 against its source")))
        settle()
        compose.onNodeWithText("Nova would like to start this in Thesis").assertExists()
        assertTrue("nothing starts by itself", repo.missionStarts.isEmpty())
    }

    @Test fun novaConversation() = scene("nova-conversation") {
        await("Allow Bash to run this?")
        compose.onNodeWithContentDescription("Ask Nova").performClick()
        settle()
        repo.nova.value = NovaDirective(2, repo.activeEnvironmentId.value!!, MissionPresentDirective(MissionPresentAction.OPEN_SHEET, threadId = "th-pinned-release"))
        settle()
        press("Open “Prepare the 1.4 release”")
        compose.onNodeWithContentDescription("Back").performClick()
        settle()
        compose.onNodeWithText("Nova").assertExists()
    }

    /** A pairing link that opens the app leads to that computer, and waits for a yes. */
    @Test fun pairingLink() = scene("connect-link", link = "https://studio-mac.tailabc123.ts.net:8443/pair#code=7KQ2M9XD4TRA") {
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Pair with", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Pair").assertExists()
    }

    @Test fun backKeepsThePlace() = scene("back-keeps-place") {
        await("Allow Bash to run this?")
        tab("Settled")
        await("Draft the release notes for 1.2")
        press("Draft the release notes for 1.2")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        settle()
        compose.onNode(hasText("Settled") and isSelectable()).assertIsSelected()
        tab("Computers")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        settle()
        compose.onNode(hasText("Inbox") and isSelectable() and hasAnySibling(hasText("Profiles"))).assertIsSelected()
    }
}
