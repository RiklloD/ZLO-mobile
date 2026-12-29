# ZLO Mobile

The app is the garden: the same 3D garden as Mission Control on the computer, painted by the same shader from the same
code, and one sheet of smoked glass over it. The sheet always tells of what the camera is at.

This is the design since 0.11.0 (`blood/`). What the app before it looked like is under "The Kotlin app" at the end.

## The one idea

- The camera is the navigation. The whole garden is home, a planet is a profile, a moon is a conversation, the lantern is Nova.
- One sheet, three rests: a sentence at the foot, half the page, all but a strip. A conversation keeps a strip of its planet over it.
- One line at the foot, always in the thumb's place. Its words go to Nova, or to the profile the person is at.
- Back is always one step out, down to the whole garden. So is a tap on bare sand, and a pull on the sheet's head.
- No tabs, no second place for the same thing. Computers are behind the computer's name, everything else behind the lens.

## What a finger does

| Where | Way | What |
| --- | --- | --- |
| Garden | sideways | turns it; at a planet a flick goes to the next one |
| Garden | up, down | moves the sheet |
| Garden | two fingers | in to a planet, out to the whole |
| Garden | rest | a planet: give it work. A moon: what can be done with it |
| Sheet | up, down | the sheet rises first, then its list scrolls; back the same way |
| Row | left, right | settle, later |
| Row | rest | everything that can be done with it |
| Walk | left, right | the next card, the one before |

A tick is felt at every threshold and something heavier when a thing is done (`Screen.feel`).

## The walk

"Go through all 4" takes the person from card to card, the camera flying to each planet: decisions first, then what
stopped, then new results. A light carries an answer to its planet. It ends with the whole garden and a word on what was
done. What is opened from a card lies over it, and Back returns to the card.

On an approval every answer has the same weight and nothing is suggested. Only a question may name a pick.

## Colour

Colour means something. Lime waits on the person, red is broken, an ember may hang, cream is the lantern's light on what is
at work. Everything else is the ink of the text at some strength. A profile's planet and a provider's mark have their own.
Green and red numbers are lines of code, nowhere else.

| | Dark | Light |
| --- | --- | --- |
| ground | #0F0F0F | #F5F4F0 |
| text / muted / faint | #F2F2F0 / #AAA59E / #827C74 | #141413 / #524F49 / #6F6A61 |
| waits (lime) | #DAFA9C | #3D5C06 |
| broken | #E86F5B | #B03025 |
| may hang | #F2A94B | #9C5A0C |

## Making things

- Everything lies on the glass (`pane.glass`). What is filled is a wash of the text's ink, 5 to 10 %, never a grey of its own.
- One filled button on a page: lime when something waits (`Kind.Lit`), else the text's own ink (`Kind.Strong`).
- A profile's face is its planet (`garden.face`), a state is its moon (`garden.mark`), progress is the garden's ring. They are
  small paintings of the same shader, made once.
- Host Grotesk, as on the computer. A sentence 22 to 27, a title 16, words 14 to 16, at least 12.
- Whatever is pressed is at least 44 points high.
- Names in the garden: planets where the rig puts them, moons under their moon and only on bare sand. None while the camera dives.
- Wider than tall: the sheet stands at the right, all of its height.
- Motion off in Android's settings: everything is where it goes to at once. A phone that can't paint the garden gets plain discs.

## The Kotlin app

What follows is about the app up to 0.9 (`app/`, `core/ui`, `feature/`).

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

- Home with projects — `home`, `home-light`, `home-small` (320 dp, type at 130 %), `home-below`, `home-tasks`, `home-stale`, `home-answered`, `home-own-words`, `back-keeps-place`
- Projects and profiles — `project-thread`, `settled`, `profiles-mission`, `profile-mission`, `profile-mission-below`, `profile-start`
- Nova and starting — `start`, `start-nova`, `nova-proposes`, `nova-conversation`
- Computers from before Mission Control — `older-computer`; every `inbox*` and `profile*` scene below
- Pairing and hosts — `connect`, `connect-progress`, `connect-link`, `computers`, `devices`, `monitor-settings`
- Home — `inbox`, `inbox-light`, `inbox-empty`, `profiles`, `profile-detail`, `search`
- Shelves — `inbox-working`, `inbox-snoozed`, `inbox-settled`, `inbox-settled-long`
- Thread — `thread`, `thread-light`, `thread-approval`, `thread-question`, `thread-secret`, `thread-failed`, `composer-keyboard`, `thread-selected`
- Continue on another computer — `inbox-continue-on`, `inbox-move-sending`, `inbox-move-failed`, `thread-moved`
- Draft and models — `new-thread`, `new-thread-selected`, `picker`, `picker-light`, `picker-search`
- Inspector — `inspector-subagents`, `inspector-queue`, `inspector-git`
- Components — `gallery`, `gallery-sheet`

Add a test to `app/src/screens/kotlin/Screens.kt`, or to `MissionScreens.kt` for a computer with Mission Control. Use a fresh fake container per test,
call the production entry point and drive actions through Compose semantics in `interact`.
Use `settle()` between navigation and the next interaction. Extend `FakeZloRepository`
with synthetic data for new states. The scene name becomes the filename.

```kt
@Test fun example() = scene("example", dark = false) {
    DevicesScreen(container) {}
}
```

## Mission Control on a phone

The phone is an inbox, not a map. The desktop's planets were tried here in 0.8.0 and taken out again:
a phone is opened to see what came in and answer it. The projects are the same ones, as rows. The logic is in
`feature/inbox/.../mission/Home.kt` and `Work.kt`, without Compose and tested by itself.

- Three tabs — Inbox, Profiles, Computers. The inbox has four shelves: Inbox, Working, Snoozed, Settled. Nothing else is a place.
- The inbox is in the order of what it needs — decisions first with their answers in the row, then new results, then the rest.
- A project is a row and its conversation. It says one thing — what it asks, else what it does, else what came of it.
- Settled holds the history, by day, with what came of each project.
- Marks, strongest first — asks (ember), broken (red), news (green tick), working, still. Each has a shape of its own and is said in words for a screen reader.
- A computer without `/mission/map` (404) has the same three tabs with plain conversations.
- Answers — on an approval, sign-in, secret or link every answer has the same weight and nothing is suggested. Only a question, failed check or stopped turn shows a recommendation. The request is shown in full, or its conversation is where it is answered.
- An answer is out of sight at once and comes back with the reason if it didn't get through. A map kept from before can be read, not answered.
- Every change names the computer it was made on. If another one is active by then it is refused, not sent.
- Nova never moves the person. A proposal waits for Start. If a new project appears in that profile with the same goal, the phone offers to open it. Other navigation suggestions appear only in her conversation.
- One hint stream. `/mission/events` replaces `/inbox/events` where there is one: both draw on the same three streams per person, and the desktop app holds two.

## Tokens

Use `ZloMobileTheme`, `ZloTheme.colors` and `ZloTheme.type` from `core/ui`.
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

## Kit

There is no Material library. `com.zlo.mobile.core.ui.kit` draws on Compose foundation: text, buttons, fields, `Sheet`,
`AlertDialog`, `DropdownMenu`, `SnackbarHost`, `PullToRefreshBox`, `SwipeRow`. Icons are `Glyph`, from Lucide (ISC).
Dots in a Bayer pattern are the one ornament: `DitherProgress`, `DitherSpinner`, `DitherWave`. They move only when work does.

## Speed

- A conversation is on the disk before it is opened: the inbox warms its first rows, and an opened one is kept.
  The first frame shows it, the computer's answer replaces it.
- JSON is parsed once, off the main thread.
- A motion is 110 to 240 ms (`Motion`) and never holds up a press.
- `scripts/profile.sh` records the baseline and startup profiles on an emulator. Run it after the start or the inbox changes much.
- Weigh a new library before adding it. The APK is about 2 MB.

## Components

Import from `com.zlo.mobile.core.ui.components`.

- ZloTopBar — one screen title with optional back and trailing actions.
- ZloBottomBar — the three tabs, with the count of decisions on Inbox. It is part of a tab's page and moves with it.
- Mark, StatusMark — how something stands, as a shape.
- DecisionBody — a decision and its answers, the same in a row and in a conversation.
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
