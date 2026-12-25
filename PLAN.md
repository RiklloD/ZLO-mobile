# ZLO Mobile — Android Companion App Plan

> The home described below as "Redesigned Thread Organizing" is what a computer from before Mission Control
> still shows. Since the garden, the app is laid out as `DESIGN.md` says under "Mission Control on a phone".

## Overview

**ZLO Mobile** is a native Android application (Kotlin + Jetpack Compose, Material 3) for connecting to a user's ZLO backend over Tailscale to monitor threads, triage approvals/subagents, and start/steer threads from their phone.

### Architectural Decisions (Reviewed with Fable 5.2)

1. **Clean Native Kotlin/Compose (no fork of `pingdotgg/t3code/apps/mobile`)**:
   - `t3code/apps/mobile` is pinned to canary Expo 58 / RN 0.88 / custom patched tarballs / 12 Nitro native modules / Clerk / Effect / WebSocket RPC.
   - ZLO speaks HTTP REST + SSE + Tailscale (remote environments wire contract v1, already shipped in `/Users/me/ironclaw`), and we are completely redesigning the thread organizing & UI.
   - Native Android gives us crisp 120Hz Compose UI, real OkHttp HTTP/2 + SSE control, Android Keystore AES-GCM encrypted token storage + DataStore, CameraX + ZXing QR pairing, native IME insets (`imePadding`), and opt-in foreground monitoring notifications.
2. **No Room / No Hilt / No KSP in v1**:
   - The ZLO backend is the source of truth; the last `/inbox` JSON snapshot is cached locally on disk for instant cold-start rendering.
   - Manual DI through a frozen `AppContainer` eliminates annotation-processor coupling and merge conflicts across parallel modules.
3. **ZLO Protocol Discipline**:
   - **One app-wide `StreamLane`**: at most 1 active thread SSE stream + 1 hint stream, which is Mission Control's or, on an older computer, the inbox's (ZLO caps SSE at 3 per user across desktop + web + mobile!). Close both on `ON_STOP` unless the opt-in foreground monitor service is active (which holds only the inbox stream).
   - **Custom OkHttp SSE loop**: resends `Last-Event-ID`, uses `Authorization: Bearer` header (never `?token=`), treats HTTP `204` as superseded-stop, falls back to polling on `429`, cleanly resumes after 5-minute server lifetime close, uses 60s socket `readTimeout` as watchdog for 25s SSE keep-alive comments, and uses jittered `1/2/4/8/16/30s` backoff respecting `Retry-After` (reset after 15s open).
   - **Inbox invalidation**: `/inbox/events` carries hints with no replay — refetch `GET /api/webchat/v2/inbox` on connect, reconnect, and resume.
   - **CLI-provider polling**: When `QueueDoc.isExternalRun` (`runtime != "ironclaw" && running`), poll timeline + queue + tasks every 2.5s while foregrounded.
   - **Cleartext allowlist**: Manifest allows cleartext so Tailscale private listener `http://100.64.0.0/10:<port>` and local dev `http://127.0.0.1:3000` work, while `CleartextAllowlistInterceptor` in OkHttp strictly blocks cleartext to all non-allowlisted hosts and blocks cross-origin / HTTPS→HTTP downgrade redirects.
   - **Tailscale pairing**: Prefer `tailnet_url` (HTTPS identity listener) for one-click `POST /api/auth/pair/tailnet`; support QR/link `/pair#code=XXXX-XXXX-XXXX`, manual code, and legacy `#token=`. Re-verify `environment_id` on connect; pair with full scopes (default) and surface `403 scope_required` clearly.

### Redesigned Thread Organizing & UX (Better Than `t3code` Mobile)

- **2 Bottom Destinations**:
  1. **Inbox (Focus Mission Control)**:
     - Top bar: Active ZLO host switcher pill (live SSE dot) + Search button + Monitor/Settings button.
     - **Needs You** sticky priority section: threads with `status == needs_input` (including delegated child threads!), lazy-fetching active gates & `/api/agent-requests` so you see *why* it needs you right on the card.
     - **Pinned** compact horizontal rail right under Needs You so pinned work is always 1 tap away.
     - **Running Now**: live pulsing indicator, elapsed timer (`working_since`), model pills, and collapsible **Subagent Tree** (`parent_thread_id` children folded under parent with `"2 subagents · 1 needs you"` summary; orphaned/settled-parent children surfaced safely).
     - **Ready & Recent**: `Done`, `Woke`, `Failed`, `Interrupted`, `Limited`, and active inbox threads — cleanly separated and fast even with 1,600+ rows.
     - **Swipe discipline**: single end-to-start swipe to **Settle** (with Undo snackbar); **Pin / Snooze (1h, Later today, Tomorrow) / Delete** in a clean long-press bottom sheet (no predictive-back collisions).
  2. **Profiles**:
     - Grouped by ZLO `section` (e.g. Dev, Work, Personal, Unsectioned).
     - Cards show profile monogram/icon, working folder, git branch, live activity dot, and thread count.
     - Tap a profile -> scoped thread list (Pinned / Active / Settled) + 1-tap "New Thread in [Profile]".
- **Top-bar Search & Archive**:
  - Instant title + backend `/history/search`, filter chips (`Pinned`, `Snoozed`, `Settled`, `Automations`, Profile chips).
- **1-Tap New Thread Bottom Sheet (Draft-Saved Saga)**:
  - Pre-selects active/last-used Profile, Provider/Model/Effort pill, optional Worktree toggle & Goal, prompt + image/file attachments.
  - Saves draft locally first, creates thread, navigates immediately, applies route/worktree/goal, sends initial message with stable `client_action_id`.
- **Calm Live Thread Monitor & Chat**:
  - Minimal top bar (Parent breadcrumb if child thread, title, profile/branch subtitle, Inspector sheet button).
  - Sticky Attention Strip for active Tool Approval Gate (Approve / Always / Decline + feedback), Agent Secret / Machine Link Request, or Goal Check.
  - Block-cached, throttled Markdown + syntax-highlighted code blocks (horizontal scroll + Copy) + collapsible tool/commentary groups + inline live subagent cards.
  - Adaptive IME-aware composer (`imePadding()`): Idle send + attachments + model pill + slash commands; Running stop pill + Steer/Queue delivery badge + long-press Send to choose Steer vs Queue.
- **Inspector Bottom Sheet (v1)**:
  - **Subagents & Lineage** (live child progress, cancel, jump to child, Fork, Offload)
  - **Queue** (held banner, hold/release, edit/remove/promote/send-now)
  - **Git** (branch, ahead/behind, changed files, stage/unstage/discard/undo-turn, unified diff viewer)
- **Opt-in Background Monitor & Notifications**:
  - Foreground service holding only the inbox SSE stream while threads are working or need input; high-priority **Needs Input** & default **Done/Failed** notifications (tapping opens thread; no lock-screen unauthenticated mutations).

## Module Ownership (Zero-Overlap Parallel Build)

- **Orchestrator (Phase 0 & Phase 2)**: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, `:core:model`, `:core:ui`, `:app`
- **Worker A (`claude-opus-5-5`, worktree)**: `:core:net` + `:feature:connect`
- **Worker B (`claude-opus-5-5`, worktree)**: `:feature:inbox`
- **Worker C (`claude-opus-5-5`, worktree)**: `:feature:thread`
- **Worker D (`claude-opus-5-5`, worktree)**: `:feature:inspector` + `:feature:notify`
