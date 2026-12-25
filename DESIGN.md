# ZLO Mobile

One plane, with hairlines and small neutral steps for structure. Keep the chrome quiet.
Use monochrome actions, brand colours for identity and ember for attention.
No shadows, gradients, coloured idle surfaces or separate effort buttons.

## See the app

From the repository root, with the Android SDK configured, run

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew -Pscreens :app:testDebugUnitTest --tests '*Screens' --console=plain -q
```

Open `build/screens/*.png` (ignored by Git). Start with `gallery`, `gallery-sheet`, `picker` and `inbox`.
For one scene replace the filter with e.g. `--tests '*Screens.pickerLight'`.
The opt-in property adds only the debug test source and dependencies needed for rendering.
The first render downloads Robolectric's Android runtime from Maven Central.
These are Compose UI tests using native Robolectric graphics on API 35 at 412 × 915 dp
(824 × 1830 px). They draw the activity and its dialog windows. System UI isn't painted.
The keyboard scene reserves 320 dp for an IME. Check real IME animation, system bars,
touch feedback and haptics on a phone. Relative times and animation frames can vary.

Each name below is a PNG stem in `build/screens/`.

`MissionScreens` press the real controls through the app's root and check what is sent.
Run both classes with `--tests '*Screens'`, or only those with `--tests '*MissionScreens'`.

- Garden — `garden`, `garden-light`, `garden-small` (320 dp, type at 130 %), `garden-loading`, `garden-offline`, `garden-stale`, `garden-empty`
- Desk — `desk`, `desk-light`, `desk-small`, `desk-below`, `desk-answered`, `desk-own-words`
- Project and profile — `project-working`, `project-done`, `project-goes-on`, `project-settled`, `planet`, `planet-below`, `planet-start`
- History and Nova — `history`, `history-search`, `nova-proposes`, `nova-conversation`
- Computers from before Mission Control — `older-computer`, `switched-to-older`; every `inbox*` and `profile*` scene below
- Pairing and hosts — `connect`, `connect-progress`, `computers`, `devices`, `monitor-settings`
- Home — `inbox`, `inbox-light`, `inbox-empty`, `profiles`, `profile-detail`, `search`
- Shelves — `inbox-working-open`, `inbox-working`, `inbox-snoozed`, `inbox-settled`, `inbox-settled-long`
- Thread — `thread`, `thread-light`, `thread-approval`, `thread-failed`, `composer-keyboard`, `thread-selected`
- Continue on another computer — `inbox-continue-on`, `inbox-move-sending`, `inbox-move-failed`, `thread-moved`
- Draft and models — `new-thread`, `new-thread-selected`, `picker`, `picker-light`, `picker-search`
- Inspector — `inspector-subagents`, `inspector-queue`, `inspector-git`
- Components — `gallery`, `gallery-sheet`

Add a test to `app/src/screens/kotlin/Screens.kt`, or to `MissionScreens.kt` for the garden. Use a fresh fake container per test,
call the production entry point and drive actions through Compose semantics in `interact`.
Use `settle()` between navigation and the next interaction. Extend `FakeZloRepository`
with synthetic data for new states. The scene name becomes the filename.

```kt
@Test fun example() = scene("example", dark = false) {
    DevicesScreen(container) {}
}
```

## Mission Control on a phone

The rules follow the desktop's garden (`tools/ironclaw_blood/app/mission` in ZLO). The logic is in
`feature/inbox/.../mission/Garden.kt`, without Compose and tested by itself.

- Four places — Garden, Desk, History, Computers. A computer without `/mission/map` (404) keeps Inbox, Profiles, Computers.
- A planet is a profile. The moons on its ring are its projects; each notch outside is a project settled in the last 14 days, today's at the top.
- Signs, strongest first — asks (ember, ringed), broken (red cross), news (filled), working (amber arc), still (hollow). Each has a shape of its own and is said in words beside it.
- A project says one thing — what it asks, else what it does, else what came of it.
- Planets keep the computer's order. Only profiles without projects move, to Quiet.
- Answers — on an approval, sign-in, secret or link every answer has the same weight and nothing is suggested. Only a question, failed check or stopped turn shows a recommendation. The request is shown in full, or its conversation is where it is answered.
- An answer is out of sight at once and comes back with the reason if it didn't get through. A map kept from before can be read, not answered.
- Every change names the computer it was made on. If another one is active by then it is refused, not sent.
- Nova never moves the person. A proposal waits for Start. If a new project appears in that profile with the same goal, the phone offers to open it. Other navigation suggestions appear only in her conversation.
- One hint stream. `/mission/events` replaces `/inbox/events` where there is one: both draw on the same three streams per person, and the desktop app holds two.

## Tokens

Use `ZloMobileTheme`, `ZloTheme.colors` and `MaterialTheme.typography` from `core/ui`.
The root scaffold owns safe insets. Don't reapply them in nested screens.

| Colour | Dark | Light |
| --- | --- | --- |
| surfaceCanvas / shell | #050505 / #050505 | #FDFDFC / #F3F2EF |
| surfaceCard / surfaceElevated | #0F0F0F / #1A1A1A | #FFFFFF / #E9E8E4 |
| textPrimary | #EDEDED | #1C1B1A |
| textSecondary | #9E9E9E | #5F5E5A |
| textTertiary | #666666 | #8F8D88 |
| accent / statusNeedsInput | #FF8A4C / #FF8A4C | #E8590C / #B44108 |
| warning / statusWorking / statusLimited | #FBBF24 | #B45309 |
| danger / statusFailed | #F87171 | #DC2626 |
| success / statusDone | #4ADE80 | #15803D |
| hairline / borderStrong | white 8% / 14% | black 9% / 16% |

Use secondary for readable muted text. Reserve tertiary for nonessential marks.
Use the status *Bg washes as supplied. Primary buttons use a textPrimary fill and a canvas-coloured label.

- Geist for prose and UI, GeistMono for code and compact data. OFL in `core/ui/src/main/assets/Geist-OFL.txt`.
- Type in sp, large to small — display 48/40/34, headline 30/26/22, title 19/16/14, body 16/14/13, label 14/12/11 (small is mono).
- Space in dp — xs 4, sm 8, md 12, lg 16, gutter 20, xl 24, xxl 32.
- Radius in dp — small 6, field 10, card 14, sheet 22. Use CircleShape for pills.
- ZloTheme.hairline 0.5 dp, stroke 1 dp. Interactive targets at least 48 dp.

## Components

Import from `com.zlo.mobile.core.ui.components`.

- ZloTopBar — one screen title with optional back and trailing actions.
- ZloBottomBar — top-level destinations only, `ZloTab.mission` or `ZloTab.classic`, with the Desk's count.
- Planet, SignMark, Standing, NovaBar, AttentionCard — Mission Control's own, in `feature/inbox/.../mission`.
- ZloSectionHeader — quiet group heading and optional action.
- ZloListRow — title, subtitle, optional identity and trailing status or action.
- ZloCard — group related rows with one outline.
- StatusPill — run status with an icon, text and colour.
- SnoozedMark — inbox snooze state independent of run status.
- ProfileMonogram — stable coloured initials when a profile has no artwork.
- ProviderMark — desktop provider identity by ID, neutral initial for custom hosts.
- EngineBadge — compact read-only model metadata.
- ZloChip — selectable filter.
- ZloPrimaryButton — the main action.
- ZloSecondaryButton — outlined alternative.
- ZloTextButton — low-priority action.
- ZloTextField — single-line input with optional icons and error state.
- ZloSheet — full-width modal content with a grab handle and system insets.
- ZloEmptyState — empty list or page with an optional next action.
- ZloNotice — inline information or error.
- ZloSkeletonLine — static loading placeholder, constrain width with a modifier.
- ModelPill — a single entry point for provider, model and thinking.
- ModelPickerSheet — group available ProviderInfo rows and edit a local selection.
  Callers own visibility, catalog filtering and persistence. Apply returns original IDs.
  Auto maps to null. Thinking stops follow effortsForModel and disappear when unsupported.
  On a model switch only compatible efforts survive. Dismiss discards edits.

Provider artwork follows the desktop ZLO brand mapping (T3 Code and Lobe Icons).
Marks remain trademarks of their respective owners.
