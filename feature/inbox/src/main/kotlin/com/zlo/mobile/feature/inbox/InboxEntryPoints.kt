package com.zlo.mobile.feature.inbox

import androidx.compose.runtime.Composable
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.feature.inbox.ui.InboxHome
import com.zlo.mobile.feature.inbox.ui.NewThreadSheet
import com.zlo.mobile.feature.inbox.ui.ProfileDetail
import com.zlo.mobile.feature.inbox.ui.ProfilesDirectory
import com.zlo.mobile.feature.inbox.ui.SearchArchive

/**
 * The desktop's shelves: Inbox (pinned and inbox threads, with what needs you first and
 * a folded Working shelf), Working, Snoozed and Settled, kept live from `/inbox/events`.
 */
@Composable
fun InboxHomeScreen(
    container: AppContainer,
    onOpenThread: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onOpenMonitorSettings: () -> Unit,
    onNewThread: (profileId: String?) -> Unit,
    /** Set where the garden is the home and this is the list of every conversation behind it. */
    onBack: (() -> Unit)? = null,
) {
    InboxHome(
        container = container,
        onOpenThread = onOpenThread,
        onOpenSearch = onOpenSearch,
        onOpenHostSwitcher = onOpenHostSwitcher,
        onOpenMonitorSettings = onOpenMonitorSettings,
        onNewThread = onNewThread,
        onBack = onBack,
    )
}

/** Profiles grouped by section, with live needs-you / running counts. */
@Composable
fun ProfilesScreen(
    container: AppContainer,
    onOpenProfile: (String) -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onNewThread: (profileId: String?) -> Unit,
) {
    ProfilesDirectory(
        container = container,
        onOpenProfile = onOpenProfile,
        onOpenHostSwitcher = onOpenHostSwitcher,
        onOpenSearch = onOpenSearch,
        onNewThread = onNewThread,
    )
}

/** One profile's threads, split into Active / Pinned / Settled. */
@Composable
fun ProfileDetailScreen(
    container: AppContainer,
    profileId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onNewThread: (profileId: String) -> Unit,
) {
    ProfileDetail(
        container = container,
        profileId = profileId,
        onBack = onBack,
        onOpenThread = onOpenThread,
        onNewThread = onNewThread,
    )
}

/** Instant local title search plus debounced backend full-text history search. */
@Composable
fun SearchArchiveScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
) {
    SearchArchive(
        container = container,
        onBack = onBack,
        onOpenThread = onOpenThread,
    )
}

/** Draft-saved, retry-safe new thread composer. */
@Composable
fun NewThreadBottomSheet(
    container: AppContainer,
    initialProfileId: String?,
    onDismiss: () -> Unit,
    onThreadCreated: (String) -> Unit,
    /** Words to begin with, from something Nova or a result suggested. */
    initialPrompt: String? = null,
) {
    NewThreadSheet(
        container = container,
        initialProfileId = initialProfileId,
        initialPrompt = initialPrompt,
        onDismiss = onDismiss,
        onThreadCreated = onThreadCreated,
    )
}
