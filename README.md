# ZLO Mobile

Android app for [ZLO](https://github.com/RiklloD/ZLO): what your computers are working on, in your pocket, over Tailscale.

- **The garden** — Mission Control's own, in 3D: a planet for each profile, a moon for each conversation, a lantern for Nova. Turn it with a finger, tap or pinch into a planet, flick to the next one.
- **The sheet** — over the garden, always about what you are looking at. At home it says in a sentence how the day stands, then what waits on you, new results and what is at work. Swipe a row left to settle it, right for later; hold it for everything else.
- **The walk** — "Go through all" takes you from planet to planet, one decision or result at a time.
- **The line** — at the foot of the screen: ask Nova, or give a profile work. Hold a planet to do the same. The paperclip adds photos or files, here and in every conversation.

Behind the lens at the top is every profile and conversation; behind the computer's name are the computers this phone is paired with, paired devices and background alerts. Model choice, queue, subagents, Git and moving to another computer are in the conversation.

## Install

Download `zlo-mobile.apk` from the [latest release](https://github.com/RiklloD/ZLO-mobile/releases/latest) on your phone and open it. Android asks once to allow installs from your browser. It needs Android 9 or newer on a 64-bit phone.

## Pair

1. Install Tailscale on the phone and sign in to the same tailnet as your computer.
2. On the computer, open ZLO → Settings → Computers and turn on Tailscale access.
3. Scan the QR code shown there with ZLO Mobile, or with the phone camera. Or type the computer's Tailscale address; the app finds it and pairs by itself, asking for a pairing code only when it has to.

## Build

The app is written in Blood, in [`blood/`](blood/README.md), with the desktop app's own client. It needs JDK 17, the Android SDK (platform 36), its NDK, Blood 0.0.23, naga 30 and a checkout of ZLO.

```bash
export ANDROID_NDK_HOME=/path/to/ndk/28.2.13676358 ZLO_REPO=/path/to/ZLO
blood/build.sh
JAVA_HOME=/path/to/jdk17 ./gradlew -Pblood :blood:assembleRelease
```

The Kotlin app of 0.9.0 and before is still in `app/` and `feature/`; both use `core/`.

The release build is signed when `~/.zlo-mobile/keystore.properties` exists (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); otherwise it is left unsigned.
