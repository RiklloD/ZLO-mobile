package com.zlo.mobile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.*
import com.zlo.mobile.core.ui.components.*
import com.zlo.mobile.core.ui.theme.*
import com.zlo.mobile.feature.connect.*
import com.zlo.mobile.feature.inbox.*
import com.zlo.mobile.feature.inspector.ThreadInspectorSheet
import com.zlo.mobile.feature.notify.MonitorSettingsScreen
import com.zlo.mobile.feature.thread.ThreadScreen
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Screens {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val container = FakeAppContainer()
    private val main = "th-main-build"

    private fun scene(name: String, dark: Boolean = true, interact: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.activity.enableEdgeToEdge()
        compose.setContent {
            ZloMobileTheme(dark) { Surface(Modifier.fillMaxSize()) { content() } }
        }
        settle()
        interact()
        settle()
        compose.runOnIdle {
            val bitmap = Bitmap.createBitmap(824, 1830, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            // Include dialog windows (Compose modal sheets) above the activity.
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

    private fun tab(label: String) = compose.onNodeWithText(label).performClick()

    @Test fun inboxLoading() = inboxVariant("loading")
    @Test fun inboxError() = inboxVariant("error")
    @Test fun inboxLong() = inboxVariant("long")

    private fun inboxVariant(mode: String) {
        val app = inboxFixture(mode, container)
        scene("inbox-$mode") { ZloAppRoot(app, null) {} }
    }

    @Test fun inboxActions() = scene("inbox-actions", interact = {
        compose.onNodeWithContentDescription("Actions for ZLO v1.3 release checklist & migration notes").performClick()
        settle()
        compose.onNodeWithText("Unpin").assertExists()
    }) { ZloAppRoot(container, null) {} }

    @Test fun inboxContinueOn() = scene("inbox-continue-on", interact = {
        compose.onNodeWithContentDescription("Actions for ZLO v1.3 release checklist & migration notes").performClick()
        settle()
        compose.onNodeWithText("Continue on Fedora").assertExists()
    }) {
        container.repository.addOtherComputer()
        ZloAppRoot(container, null) {}
    }

    @Test fun inboxMoveSending() = scene("inbox-move-sending") {
        container.repository.threadMoveState.value =
            ThreadMoveState.Sending(main, "ZLO v1.3 release checklist & migration notes", "env-fake-other", "Fedora")
        ZloAppRoot(container, null) {}
    }

    @Test fun inboxMoveFailed() = scene("inbox-move-failed") {
        container.repository.threadMoveState.value = ThreadMoveState.Failed(
            main, "ZLO v1.3 release checklist & migration notes", "env-fake-other", "Fedora",
            "Could not reach Fedora. Check that it is awake and on your tailnet.",
        )
        ZloAppRoot(container, null) {}
    }

    @Test fun threadMoved() = scene("thread-moved", interact = {
        compose.onNodeWithText("Open on Fedora").assertExists()
    }) {
        container.repository.addOtherComputer()
        container.repository.markMoved(main)
        Thread()
    }

    @Test fun inboxUndo() = scene("inbox-undo", interact = {
        val title = "ZLO v1.3 release checklist & migration notes"
        compose.onNodeWithText(title).performScrollTo().performTouchInput { swipeLeft() }
        settle()
        compose.onNodeWithText(title).assertDoesNotExist()
        tab("Undo")
        settle()
        compose.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Pinned").assertIsDisplayed()
    }) { ZloAppRoot(container, null) {} }

    @Test fun inboxFilter() = scene("inbox-filter", interact = {
        compose.onNodeWithText("All profiles").performClick()
        settle()
        compose.onNode(hasText("Thesis") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        settle()
        // The filter narrows every shelf, never what needs the person.
        compose.onNodeWithText("Needs you").assertExists()
        compose.onNodeWithText("Synthesize literature review section 3").assertExists()
        compose.onNodeWithText("Plan the 1.4 milestones").assertDoesNotExist()
    }) { ZloAppRoot(container, null) {} }

    private fun shelf(label: String) = compose.onNode(hasText(label) and isSelectable()).performClick()

    @Test fun inboxWorkingOpen() = scene("inbox-working-open", interact = {
        compose.onNodeWithText("Rewrite the pairing guide").assertDoesNotExist()
        compose.onNode(hasText("Working") and hasClickAction() and !isSelectable()).performClick()
        settle()
        compose.onNodeWithText("Rewrite the pairing guide").assertExists()
    }) { ZloAppRoot(container, null) {} }

    @Test fun inboxWorking() = scene("inbox-working", interact = {
        shelf("Working")
        settle()
        compose.onNodeWithText("Build the ZLO Android app").assertExists()
        compose.onNodeWithText("Plan the 1.4 milestones").assertDoesNotExist()
    }) { ZloAppRoot(container, null) {} }

    @Test fun inboxSnoozed() = scene("inbox-snoozed", interact = {
        shelf("Snoozed")
        settle()
        compose.onNodeWithText("Compare hosting costs for the relay").assertExists()
        compose.onNodeWithText("Wake").assertExists()
    }) { ZloAppRoot(container, null) {} }

    @Test fun inboxSettled() = scene("inbox-settled", interact = {
        shelf("Settled")
        settle()
        compose.onAllNodesWithText("Unsettle").assertCountEquals(5)
        // Unsettle sends the row back to the inbox and off this shelf.
        compose.onAllNodesWithText("Unsettle")[0].performClick()
        settle()
        compose.onAllNodesWithText("Unsettle").assertCountEquals(4)
    }) { ZloAppRoot(container, null) {} }

    @Test fun inboxSettledLong() {
        val many = FakeAppContainer(FakeZloRepository(settledExtra = 1_600))
        scene("inbox-settled-long", interact = {
            shelf("Settled")
            settle()
            compose.onNodeWithText("1,605").assertExists()
        }) { ZloAppRoot(many, null) {} }
    }

    @Test fun searchEmpty() = scene("search-empty", interact = {
        compose.onNode(hasSetTextAction()).performTextInput("nonexistent")
    }) { SearchArchiveScreen(container, {}, {}) }

    @Test fun profileEmpty() = scene("profile-empty", interact = {
        tab("Pinned")
    }) { ProfileDetailScreen(container, "zlo-mobile", {}, {}, {}) }

    @Test fun draftOptions() = scene("new-thread-options", interact = {
        compose.onNode(hasSetTextAction()).performTextInput("Review the release checklist and flag anything still open.")
        compose.onNodeWithContentDescription("Thread options").performClick()
        settle()
        tab("Goal")
        settle()
        compose.onNodeWithContentDescription("Send").assertIsEnabled()
    }) {
        ZloAppRoot(container, null) {}
        NewThreadBottomSheet(container, "zlo-mobile", {}, {})
    }

    @Test fun draftProfiles() = scene("new-thread-profiles", interact = {
        compose.onNodeWithContentDescription("Choose profile").performClick()
    }) {
        ZloAppRoot(container, null) {}
        NewThreadBottomSheet(container, "zlo-mobile", {}, {})
    }

    @Test fun inbox() = scene("inbox", interact = {
        // Exactly the pinned and inbox threads: no side chat, nothing settled or snoozed, and the
        // working threads folded away on their shelf.
        compose.onNodeWithText("Side chat").assertDoesNotExist()
        compose.onNodeWithText("Compare hosting costs for the relay").assertDoesNotExist()
        compose.onNodeWithText("Draft the release notes for 1.2").assertDoesNotExist()
        compose.onNodeWithText("Build the ZLO Android app").assertDoesNotExist()
        compose.onNodeWithText("ZLO v1.3 release checklist & migration notes").assertExists()
    }) { ZloAppRoot(container, null) {} }
    @Test fun inboxLight() = scene("inbox-light", false) { ZloAppRoot(container, null) {} }
    @Test fun empty() {
        val empty = FakeAppContainer(FakeZloRepository(emptyInbox = true))
        scene("inbox-empty") { ZloAppRoot(empty, null) {} }
    }
    @Test fun profiles() = scene("profiles", interact = { tab("Profiles") }) { ZloAppRoot(container, null) {} }
    @Test fun computers() = scene("computers", interact = { tab("Computers") }) { ZloAppRoot(container, null) {} }
    @Test fun profile() = scene("profile-detail") { ProfileDetailScreen(container, "zlo-mobile", {}, {}, {}) }
    @Test fun search() = scene("search", interact = {
        compose.onNodeWithContentDescription("Search & archive").performClick()
        settle()
        compose.onNode(hasSetTextAction()).performTextInput("ZLO")
    }) { ZloAppRoot(container, null) {} }
    private fun computersFixture(unreachable: Boolean): AppContainer {
        val mac = container.repository.environments.value.single()
        val laptop = mac.copy(environmentId = "laptop", label = "Travel laptop",
            routes = listOf(SavedRoute(RouteKind.TAILNET, "https://travel.tailabc123.ts.net")))
        return object : AppContainer by container {
            override val connectionStore = object : ConnectionStore by container.repository {
                override val environments = kotlinx.coroutines.flow.MutableStateFlow(listOf(mac, laptop))
                override val connectionStatus = if (unreachable) {
                    kotlinx.coroutines.flow.MutableStateFlow<ConnectionStatus>(ConnectionStatus.Error(mac, "Offline"))
                } else container.repository.connectionStatus
            }
        }
    }

    @Test fun switcher() {
        val hosts = computersFixture(false)
        scene("host-switcher") { HostSwitcherSheet(hosts, {}, {}, {}) }
    }

    @Test fun unreachable() {
        val hosts = computersFixture(true)
        scene("computers-unreachable") { ComputersScreen(hosts, {}, {}) }
    }

    private fun pairingScene(failed: Boolean) {
        val app = object : AppContainer by container {
            override val pairingService = object : PairingService by container.repository {
                override suspend fun probeDescriptor(origin: String): Result<EnvironmentDescriptor> =
                    if (failed) Result.failure(ZloError.Unreachable("studio-mac.tailabc123.ts.net"))
                    else container.repository.probeDescriptor(origin).map { it.copy(pairing = listOf(PairingMethod.ONE_TIME_CODE)) }
            }
        }
        scene(if (failed) "connect-failed" else "connect-code") {
            ConnectScreen(app, "https://studio-mac.tailabc123.ts.net:8443", {})
        }
    }

    @Test fun codeEntry() = pairingScene(false)
    @Test fun pairingFailed() = pairingScene(true)

    @Test fun deviceAccess() = deviceScene("devices-code", "Create pairing code")
    @Test fun revokeConfirmation() = deviceScene("devices-revoke", "Revoke")

    private fun deviceScene(name: String, action: String) {
        val app = object : AppContainer by container {
            override val pairingService = object : PairingService by container.repository {
                override suspend fun listDevices() = container.repository.listDevices().map {
                    it + DeviceRecord("tablet", "Studio tablet", os = "Android", lastSeenAt = java.time.Instant.now().minusSeconds(300).toString())
                }
                override suspend fun mintPairingCode() = Result.success(
                    PairingCodeIssued("7KQ2-M9XD-4TRA", java.time.Instant.now().plusSeconds(300).toString()))
            }
        }
        scene(name, interact = {
            tab(action)
            settle()
            if (action == "Revoke") compose.onNodeWithText("Revoke Studio tablet?").assertIsDisplayed()
        }) { DevicesScreen(app) {} }
    }

    @Test fun monitorEnabled() {
        runBlocking { container.repository.update { it.copy(backgroundMonitorEnabled = true) } }
        org.robolectric.Shadows.shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        scene("monitor-enabled") { MonitorSettingsScreen(container, {}, {}) }
    }

    @Test fun devices() = scene("devices") { DevicesScreen(container) {} }
    @Test fun monitor() = scene("monitor-settings") { MonitorSettingsScreen(container, {}, {}) }
    @Test fun connect() {
        runBlocking { container.repository.removeEnvironment(container.repository.environments.value.single().environmentId) }
        scene("connect") { ZloAppRoot(container, null) {} }
    }
    @Test fun progress() {
        val probing = object : AppContainer by container {
            override val pairingService = object : PairingService by container.repository {
                override suspend fun probeDescriptor(origin: String): Result<EnvironmentDescriptor> = awaitCancellation()
            }
        }
        scene("connect-progress") { ConnectScreen(probing, "https://studio-mac.tailabc123.ts.net:8443", {}) }
    }

    @Composable private fun Thread(id: String = main) = ThreadScreen(container, id, {}, {}, {})

    private fun fixture(id: String, name: String = "thread-$id", interact: () -> Unit = {}) {
        val data = threadFixture(id, container)
        scene(name, interact = interact) { ThreadScreen(data, id, {}, {}, {}) }
    }

    @Test fun emptyThread() = fixture("empty")
    @Test fun loadingThread() = fixture("loading")
    @Test fun errorThread() = fixture("error")
    @Test fun goalCheck() = fixture("goal")
    @Test fun questionGate() = fixture("question") {
        settle()
        compose.onNodeWithText("Question").assertIsDisplayed()
        compose.onNodeWithText("Approve").assertDoesNotExist()
    }
    @Test fun longAnswer() = fixture("answer")
    @Test fun foldedTools() = fixture("tools")
    @Test fun expandedTools() = fixture("tools", "thread-tools-expanded") {
        compose.onNodeWithContentDescription("Expand").performClick()
        settle()
        compose.onNodeWithText("Startup.kt").assertIsDisplayed()
    }
    @Test fun secret() = scene("thread-secret", interact = {
        compose.onNode(hasSetTextAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Password)).performTextInput("demo-only")
    }) { Thread("th-child-net") }
    @Test fun queued() = scene("thread-queued", interact = {
        compose.onNode(hasSetTextAction()).performTextInput("Run the tests again.")
        compose.onNodeWithText("Queue").performClick()
        settle()
        compose.onNodeWithText("2 queued").assertIsDisplayed()
    }) { Thread() }

    @Test fun streaming() = scene("thread") { Thread() }
    @Test fun light() = scene("thread-light", false) { Thread() }
    @Test fun approval() = scene("thread-approval") { Thread("th-child-inbox") }
    @Test fun failed() = scene("thread-failed") { Thread("th-failed-ci") }
    @Test fun keyboard() = scene("composer-keyboard", interact = {
        compose.onNode(hasSetTextAction()).performTextInput("Check the reconnect path on Wi-Fi too.")
    }) {
        // A JVM has no soft keyboard. Reserve its footprint below the resized app.
        Column {
            Box(Modifier.weight(1f)) { Thread() }
            Spacer(Modifier.fillMaxWidth().height(320.dp).background(ZloTheme.colors.surfaceElevated))
        }
    }

    @Test fun newThread() = scene("new-thread") {
        ZloAppRoot(container, null) {}
        NewThreadBottomSheet(container, "zlo-mobile", {}, {})
    }

    private fun pickerScene(name: String, dark: Boolean) = scene(name, dark, interact = {
        compose.onNode(hasClickAction() and hasText("Opus 5.5", substring = true)).performClick()
    }) { Thread() }

    @Test fun picker() = pickerScene("picker", true)
    @Test fun pickerLight() = pickerScene("picker-light", false)

    @Test fun changeModel() = scene("picker-search", interact = {
        compose.onNode(hasClickAction() and hasText("Opus 5.5", substring = true)).performClick()
        settle()
        val field = compose.onNodeWithContentDescription("Thinking")
        field.performTouchInput { click(percentOffset(.94f, .5f)) }
        settle()
        compose.onNodeWithText("Max").assertExists()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Codex")
        compose.onNodeWithText("GPT 6.3 Astra").performClick()
        compose.onNodeWithText("Auto").assertExists()
        field.performTouchInput { click(percentOffset(.65f, .5f)) }
        compose.onNodeWithText("Medium").assertExists()
    }) { Thread() }

    @Test fun applyThreadModel() = scene("thread-selected", interact = {
        compose.onNode(hasClickAction() and hasText("Opus 5.5", substring = true)).performClick()
        settle()
        compose.onNodeWithText("Gemini 4 Neon").performClick()
        compose.onNodeWithText("Apply").performClick()
        settle()
        compose.onNode(hasClickAction() and hasText("Gemini 4 Neon", substring = true) and
            hasText("High", substring = true)).assertExists()
    }) { Thread() }

    @Test fun applyNewThreadModel() = scene("new-thread-selected", interact = {
        compose.onNode(hasClickAction() and hasText("Opus 5.5", substring = true)).performClick()
        settle()
        compose.onNodeWithText("Sonnet 5.5").performClick()
        compose.onNodeWithContentDescription("Thinking").performTouchInput { swipe(percentOffset(.08f, .5f), percentOffset(.94f, .5f)) }
        settle()
        compose.onNodeWithText("Max").assertExists()
        compose.onNodeWithText("Apply").performClick()
        settle()
        compose.onNode(hasClickAction() and hasText("Sonnet 5.5", substring = true) and
            hasText("Max", substring = true)).assertExists()
    }) {
        ZloAppRoot(container, null) {}
        NewThreadBottomSheet(container, "zlo-mobile", {}, {})
    }

    @Test fun loadingInspector() {
        val app = object : AppContainer by container {
            override val repository = object : ZloRepository by container.repository {
                override suspend fun getThreadTasks(threadId: String): Result<ThreadTasksResponse> = awaitCancellation()
            }
        }
        scene("inspector-loading") { ThreadInspectorSheet(app, main, {}, {}) }
    }

    @Test fun emptyInspector() = scene("inspector-empty") {
        ThreadInspectorSheet(container, "empty", {}, {})
    }

    @Test fun largeDiff() {
        val app = object : AppContainer by container {
            override val repository = object : ZloRepository by container.repository {
                override suspend fun getGitDiff(threadId: String, scope: GitDiffScope, path: String?) =
                    Result.success(GitPatchView(patch = buildString {
                        val file = "core/net/src/main/kotlin/ZloSseClient.kt"
                        appendLine("diff --git a/$file b/$file")
                        appendLine("--- a/$file")
                        appendLine("+++ b/$file")
                        appendLine("@@ -120,900 +120,1200 @@ class Connection {")
                        repeat(300) { n ->
                            appendLine("     fun retry$n() {")
                            appendLine("-        reconnect()")
                            appendLine("+        val delayMillis = retryPolicy.nextDelay(attempt, network.isMetered)")
                            appendLine("+        schedule(delayMillis)")
                            appendLine("     }")
                        }
                    }))
            }
        }
        scene("inspector-large-diff", interact = {
            compose.onNode(hasText("Git", substring = true) and isSelectable()).performClick()
            settle()
            tab("ZloSseClient.kt")
        }) { ThreadInspectorSheet(app, main, {}, {}) }
    }

    private fun inspector(tab: String) = scene("inspector-${tab.lowercase()}", interact = {
        compose.onNode(hasText(tab, substring = true) and isSelectable()).performClick()
    }) {
        Thread()
        ThreadInspectorSheet(androidx.compose.runtime.remember { InspectorFixture(container) }, main, {}, {})
    }

    @Test fun subagents() = inspector("Subagents")
    @Test fun queue() {
        runBlocking { container.repository.mutateQueue(main, "add", null, "Check the layout on a narrow phone.", null) }
        inspector("Queue")
    }
    @Test fun git() = inspector("Git")
    @Test fun sheetGallery() = scene("gallery-sheet") {
        ZloAppRoot(container, null) {}
        ZloSheet({}) {
            Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                ZloSectionHeader("Provider marks")
                val providers = listOf(
                    "antigravity", "arcee", "aws", "cerebras", "claude", "cloudflare", "cursor",
                    "deepinfra", "deepseek", "fireworks", "gemini", "githubcopilot", "grok", "groq",
                    "huggingface", "inception", "kilocode", "kimi", "lmstudio", "meta", "minimax",
                    "mistral", "muse", "nebius", "novita", "nvidia", "ollama", "openai",
                    "opencode", "openrouter", "pi", "qwen", "sambanova", "stepfun", "t3code",
                    "together", "upstage", "venice", "vercel", "xai", "yandex", "zai",
                )
                providers.chunked(7).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        row.forEach { ProviderMark(it, size = 26.dp) }
                    }
                }
                ZloSectionHeader("Long labels")
                ModelPill("local", "research-large-context-experimental-preview-2026", "xhigh", {})
                ZloTextField("Studio", {}, "Address", isError = true)
                ZloNotice("Enter a full address.", error = true)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    ZloSecondaryButton("Retry", {}, enabled = false)
                    ZloTextButton("Cancel", {}, enabled = false)
                }
                Spacer(Modifier.height(Space.sm))
            }
        }
    }

    @Test fun gallery() = scene("gallery") {
        Column {
            ZloTopBar("Components", onBack = {}) { ZloTextButton("Edit", {}) }
            Column(Modifier.weight(1f).padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                ZloSectionHeader("Threads")
                ZloCard {
                    ZloListRow("Resume after network changes", subtitle = "ZLO Mobile", leading = { ProfileMonogram("ZLO Mobile") },
                        trailing = { StatusPill(InboxStatus.WORKING) })
                    ZloListRow("Release checklist", subtitle = "Studio", leading = { ProfileMonogram("Studio") },
                        trailing = { StatusPill(InboxStatus.DONE) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                    StatusPill(InboxStatus.NEEDS_INPUT)
                    StatusPill(InboxStatus.FAILED)
                    SnoozedMark()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                    StatusPill(InboxStatus.BACKGROUND)
                    StatusPill(InboxStatus.INTERRUPTED)
                    StatusPill(InboxStatus.LIMITED)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                    StatusPill(InboxStatus.STOPPED)
                    StatusPill(InboxStatus.WOKE)
                    StatusPill(InboxStatus.UNKNOWN)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    ZloChip("All", true, {})
                    ZloChip("Pinned", false, {})
                    ModelPill("claude-cli", "claude-opus-5-5", "high", {})
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    listOf("codex", "gemini", "antigravity", "mistral", "deepseek", "local").forEach { ProviderMark(it) }
                    EngineBadge("gpt-6.3-astra", monospace = true)
                }
                ZloTextField("", {}, "Search all threads")
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    ZloPrimaryButton("Continue", {})
                    ZloSecondaryButton("Cancel", {})
                    ZloPrimaryButton("Save", {}, enabled = false)
                }
                ZloNotice("Changes apply to the next turn.")
                ZloNotice("Couldn’t reach Studio Mac.", error = true)
                ZloSkeletonLine(Modifier.fillMaxWidth(.68f))
                ZloEmptyState("No pinned threads", "Pin a thread to keep it here.")
            }
            ZloBottomBar(ZloTab.Garden, waiting = 2) {}
        }
    }
}
