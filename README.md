# ZLO Mobile

Android app for [ZLO](https://github.com/RiklloD/ZLO): watch and start threads on your computers from your phone, over Tailscale.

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
