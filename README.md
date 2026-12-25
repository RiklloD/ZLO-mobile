# ZLO Mobile

Android app for [ZLO](https://github.com/RiklloD/ZLO): your computers' Mission Control on your phone, over Tailscale.

- **Garden** — every profile as a planet, with the projects that grow on it and what each one is doing. Open a project for its plan, results and tasks, and go on with it from there.
- **Desk** — what waits on you, with the answers, then new results, the days ahead and what is at work.
- **History** — results and settled work by day, with search. Settled work can come back to the garden.
- **Computers** — the computers this phone is paired with.

Ask Nova or start a project from the garden or from a profile. Every conversation, with snoozing, model choice, queue, Git and moving to another computer, is behind the conversations button at the top. Background alerts are behind the monitor button.

A computer whose ZLO is from before Mission Control keeps the inbox and profiles it had.

## Install

Download `zlo-mobile.apk` from the [latest release](https://github.com/RiklloD/ZLO-mobile/releases/latest) on your phone and open it. Android asks once to allow installs from your browser.

## Pair

1. Install Tailscale on the phone and sign in to the same tailnet as your computer.
2. On the computer, open ZLO → Settings → Computers and turn on Tailscale access.
3. Scan the QR code shown there with ZLO Mobile, or with the phone camera. Or type the computer's Tailscale address; the app finds it and pairs by itself, asking for a pairing code only when it has to.

## Build

Needs JDK 17 and the Android SDK (platform 36).

```bash
JAVA_HOME=/path/to/jdk17 ./gradlew test :app:assembleRelease
```

The release build is signed when `~/.zlo-mobile/keystore.properties` exists (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); otherwise it is left unsigned.
