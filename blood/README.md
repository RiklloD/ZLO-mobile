# ZLO Mobile in Blood

The whole app, drawn and thought in Blood, with the desktop app's own client, transcript and kit. It
installs over the Kotlin app (same id, same key, same preferences), so the paired computers stay.

- `phone/`: the app. `main` is what Android calls, `model` what it knows, `hear` what comes in, `act`
  what a press does, `hands` what a finger's way does, `arrange` turns data into rows, `garden` steps and
  shows the garden, `pane` is the sheet of glass and where it rests, `walk` goes through what waits, `nova`
  words the day, `pages`, `talk`, `sheets` and `parts` draw, `still` says which rows can be replayed as they
  were, `jobs` is everything that waits or parses.
- `host/`: what paints the garden on Android's Vulkan, and the glass that shows it blurred. `build.sh` turns
  the desktop's shader into SPIR-V with `naga` and patches Blood's Android host (`apply.py`).
- `src/`: Android's side: `Engine` (computers, keys, requests, the one stream of hints), `Screen` (orders
  and events of the open window), `Monitor` (background alerts), `Scanner`, `Photo` (makes a picture fit for an agent), `Tilt`. No Compose.
- `over/`: the few lines that differ from the desktop app's client and kit, and `over/garden`, what the
  desktop's garden (`app/mission/orrery` and its words) needs to live here. `build.sh` puts them in place.

The look and the rules behind it are in `../DESIGN.md`.

## Rules that keep it quick

- The drawing thread never waits and never parses. A `Job` goes to a worker as a box and comes back as one.
- Blood never sees a token. `Engine.ask` adds it, and checks which computer answers.
- What a row says is chosen when the data comes in. A row is built again only when its stamp moves (`still`):
  whatever a row shows must be in its stamp, or it will show old words.
- Nothing runs while nothing changes. The garden is stepped and painted only while something in it moves:
  every frame of the screen in a flight, 30 a second while only light and planets move, and that only for 40
  seconds after the last touch. At rest it is a picture, and takes nothing.
- In a flight the garden is painted at as many pixels as the graphics chip did in time so far, at rest at all of them.
- Reads carry the tag of what is held, also of what was kept from the last start: unchanged is a 304.

## Build

```bash
export ANDROID_NDK_HOME=…/ndk/28.2.13676358
cargo install naga-cli --version 30.0.1       # once; NAGA says where it is
blood/build.sh check                          # types only, a few seconds
blood/build.sh                                # libzlo.so
./gradlew -Pblood :blood:assembleRelease
```

It needs Android 9 (the Kotlin app: 8) and a 64-bit ARM phone.
