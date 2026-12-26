# ZLO Mobile in Blood

The whole app, drawn and thought in Blood, with the desktop app's own client, transcript and kit. It
installs over the Kotlin app (same id, same key, same preferences), so the paired computers stay.

- `phone/`: the app. `main` is what Android calls, `model` what it knows, `hear` what comes in, `act`
  what a press does, `arrange` turns data into rows, `pages`, `talk`, `sheets` and `parts` draw,
  `still` says which rows can be replayed as they were, `jobs` is everything that waits or parses.
- `src/`: Android's side: `Engine` (computers, keys, requests, the one stream of hints), `Screen` (orders
  and events of the open window), `Monitor` (background alerts), `Scanner`. No Compose.
- `over/`: the few lines that differ from the desktop app's client and kit. `build.sh` puts them in place.

## Rules that keep it quick

- The drawing thread never waits and never parses. A `Job` goes to a worker as a box and comes back as one.
- Blood never sees a token. `Engine.ask` adds it, and checks which computer answers.
- What a row says is chosen when the data comes in. A row is built again only when its stamp moves (`still`):
  whatever a row shows must be in its stamp, or it will show old words.
- Nothing runs while nothing changes. Marks step eight times a second, only while they are on the screen.
- Reads carry the tag of what is held, also of what was kept from the last start: unchanged is a 304.

## Build

```bash
export ANDROID_NDK_HOME=…/ndk/28.2.13676358
blood/build.sh check                          # types only, a few seconds
blood/build.sh                                # libzlo.so
./gradlew -Pblood :blood:assembleRelease
```

It needs Android 9 (the Kotlin app: 8) and a 64-bit ARM phone.
