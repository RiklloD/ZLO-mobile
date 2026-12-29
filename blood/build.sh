#!/usr/bin/env bash
# Builds the app's library, `libzlo.so`, for ARM phones, from `phone/` and the desktop app's client
# and kit at the revision of ZLO below.
#   blood/build.sh check    only checks the types
#   blood/build.sh          builds build/jni/arm64-v8a/libzlo.so
# ZLO_REPO is a checkout of ZLO; BLOOD_SRC one of Blood, for its Android host.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=${ZLO_REPO:-$HOME/ZLO}
zlo_rev=b18eff11b
src=${BLOOD_SRC:-$HOME/.cache/blood-src23}
rev=f3fc22cb0beab5bef698feaf274a7d472deb61af
blood=${BLOOD:-$HOME/.local/blood-0.0.23/blood}
# naga 30: cargo install naga-cli --version 30.0.1
naga=${NAGA:-$HOME/.cache/zlo-scratch/mobile-naga/bin/naga}
zlo=$here/build/zlo/tools/ironclaw_blood
if [ "$(cat "$here/build/zlo/.rev" 2>/dev/null)" != "$zlo_rev" ]; then
  mkdir -p "$here/build/zlo"
  git -C "$repo" archive "$zlo_rev" tools/ironclaw_blood | tar -x -C "$here/build/zlo"
  (cd "$zlo" && BLOOD=$blood ./bootstrap.sh)
  echo "$zlo_rev" > "$here/build/zlo/.rev"
fi
ws=$here/build/ws
mkdir -p "$ws"
rsync -a --delete --exclude='*_tests.blood' "$zlo/client" "$zlo/kit" "$zlo/vendor" "$ws/"
cp "$here/over/client/carrier.blood" "$ws/client/"
cp "$here/over/kit/near.blood" "$ws/kit/"
python3 -I "$here/over/apply.py" "$ws/client"
cp "$zlo/package.lock" "$ws/"
# The desktop's garden, the same files; `over/garden` holds what they ask of that app.
mkdir -p "$ws/garden/orrery"
rsync -a --delete --exclude='*_tests.blood' "$zlo/app/mission/orrery/" "$ws/garden/orrery/"
cp "$zlo"/app/mission/{sky,glaze,optics,model,words}.blood "$here"/over/garden/*.blood "$ws/garden/"
git -C "$src" archive "$rev" pkg/ui/android | tar -x -C "$ws/vendor/blood"
ui=$ws/vendor/blood/pkg/ui
rm -f "$ui"/android/*_tests.blood
sed -i -e 's#"pkg/#"vendor/blood/pkg/#g' -e '/Batch { name: "tests"/d' "$ui/android/package.blood"
rsync -a --delete "$here/phone" "$ws/"
# A package's C files stay inside it.
mkdir -p "$ws/phone/android" "$ws/phone/mac"
cp -r "$ui/android/AndroidApp.h" "$ui/android/host" "$ws/phone/android/"
cp "$ui"/{ui_host_abi,ui_host_abi_gen,ui_clips,ui_icons}.h "$ws/phone/"
cp "$ui/mac/ui_types.h" "$ws/phone/mac/"
# The garden: ZLO's own shader as SPIR-V, and what paints it on a phone.
garden=$here/build/garden
mkdir -p "$garden"
tools=$(ls -d "$ANDROID_NDK_HOME"/shader-tools/linux-x86_64)
of=$(cat "$zlo"/assets/shaders/{prelude,orrery}.wgsl "$here"/host/shaders/* "$here/host/spirv.py" | cksum)
if [ "$(cat "$garden/.of" 2>/dev/null)" != "$of" ]; then
  python3 -I "$here/host/spirv.py" "$zlo/assets/shaders" "$here/host" "$garden/scene_spv.h" "$naga" "$tools"
  echo "$of" > "$garden/.of"
fi
cp "$garden/scene_spv.h" "$here"/host/scene.h "$here"/host/scene_vk.h "$here"/host/scene_vk.inc "$here"/host/scene_host.inc "$ws/phone/android/host/"
python3 -I "$here/host/apply.py" "$ws/phone/android/host"
fonts=$here/build/assets/fonts
mkdir -p "$fonts"
rm -f "$fonts"/geist*.ttf
cp "$zlo"/assets/fonts/*.ttf "$fonts/"
cat > "$ws/workspace.blood" <<'W'
Workspace {
    members: [
        "client", "kit", "garden", "phone", "vendor/blood/pkg/abi", "vendor/blood/pkg/ui", "vendor/blood/pkg/ui/android",
        "vendor/blood/pkg/ui/authority", "vendor/blood/pkg/ui/doc", "vendor/blood/pkg/ui/handoff",
        "vendor/blood/pkg/ui/render_plan", "vendor/blood/pkg/ui/tokens",
    ]
    grants: [
        Grant { via: ["http", "schedule"], caps: [.Clock] },
        Grant { via: ["http", "tls"], caps: [.Fs] },
        Grant { via: ["http", "tls.io"], caps: [.Fs, .Net] },
    ]
}
W
cd "$ws"
# The packages it builds on lie in a cache that anything may clean.
"$blood" pkg fetch > /dev/null
if [ "${1:-}" = check ]; then exec "$blood" check phone; fi
out=$here/build/jni/arm64-v8a
mkdir -p "$out"
"$blood" build zlo.phone --release --emit cdylib --target android-arm64 -o "$out/libzlo.so"
ls -l "$out/libzlo.so"
