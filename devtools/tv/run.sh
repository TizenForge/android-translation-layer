#!/usr/bin/env bash
# Runs Android apps on the TV with the runtime of this worktree and pulls the logs.
#   run.sh app <app> <out dir> [files]                 runs <app>.apk of ATLTV_APKS, or the APK <app> of the site, with sessions/<app>.json
#   run.sh apk <apk> <session.json> <out dir> [files]  runs an APK with a session file
#   run.sh profile <app> <out dir> <profile dir>       runs the debug wrapper of an app with sessions/<app>.json and the
#                                                      profile options of ART, checks the profile and copies it to <profile dir>/<app>.prof
#   run.sh junit <module> <out dir> [seconds]          runs a module of tests/junit (default 60 s) and compares it with the emulator
#   run.sh probe <out dir> [files]                     runs devtools/tv/probe, which logs the values that ATL takes from the TV
#   run.sh times <out dir>                             prints the start times of a run
#   run.sh emu <session.json> <apk or -> <out dir>     drives the steps of a session in the Android TV emulator
#   run.sh compare <session.json> <tv dir> <emu dir> <out dir>  compares the captures of the TV and of the emulator
# ATLTV_APKS names a folder with <app>.apk files. ATLTV_<name> gives the value or the secret <name> of a session.
# ATLTV_SITE optionally names a flake with these values, see "Site" in docs/testing.md. The files go to the data folder of the app.
# SESSION=<file> runs another session than sessions/<app>.json.
# MUTE=1 plays no sound. DEBUG=1 runs the debug wrapper: no files of dex2oat, and CheckJNI.
# PROFILE=<file> compiles the APK with speed-profile and this profile of ART, see the session key profile.
# It needs tizenforge on PATH, or the field tizenforge of the site. tizenforge does the install, the signature, the file copies and the log reads.
set -euo pipefail
args=("$@")
tools=$(dirname "$(realpath "$0")")
repo=$(realpath "$tools/../..")
export TMPDIR=${TMPDIR:-/var/tmp}

start_times() {
  local out=$1
  first() { tr -d '\0' < "$out/$1" | awk -v p="$2" '$0 ~ p {print $1; exit}'; }
  read -r main uptime < <(tr -d '\0' < "$out/host.log" | awk '/app_main: / {print $1, $NF; exit}')
  launch=$(cat "$out/launch.uptime")
  since() { if [ -n "$1" ]; then awk -v t="$1" -v m="$main" -v u="$uptime" -v l="$launch" 'BEGIN {printf "%.1f s", t - (m - (u - l))}'; else echo none; fi; }
  echo "times from the launch: app_main $(since "$main"), ART $(since "$(first host.log 'JNI_CreateJavaVM in')"), first frame $(since "$(first host.log 'frames: first frame')"), first app frame $(since "$(first art.log 'atltv: first app frame')"), playback $(since "$(first art.log 'atltv: media: started')")"
}

app_apk() {
  if [ -n "${ATLTV_APKS:-}" ]; then
    realpath "$ATLTV_APKS/$1.apk"
  else
    nix build --no-link --print-out-paths "${ATLTV_SITE:?set ATLTV_APKS or ATLTV_SITE, see "Site" in docs/testing.md}#lib.androidSite.apks.$1"
  fi
}

run_app() {
  local app=$1 apk
  apk=$(app_apk "$app")
  run_apk "$apk" "${SESSION:-$tools/sessions/$app.json}" "${@:2}"
}

run_profile() {
  local app=$1 out target apk
  out=$(realpath -m "$2")
  target=$(realpath "$3")
  apk=$(app_apk "$app")
  mkdir -p "$out"
  local prof
  prof=$(python3 -I "$tools/session.py" profile "$tools/sessions/$app.json" "$out/profile-session.json")
  DEBUG=1 SESSION=$out/profile-session.json run_app "$app" "$out"
  python3 -I "$repo/nix/tools/check-profile.py" "$out/$prof" "$apk"
  cp "$out/$prof" "$target/$app.prof"
  echo "profile: $target/$app.prof, framework profile: $out/framework.prof"
}

run_junit() {
  module=$1
  out=$(realpath -m "$2")
  dir=$repo/tests/junit/$module
  [ -d "$dir/src" ] || { echo "no module $module" >&2; exit 1; }
  mkdir -p "$out"
  apk=$(nix build --no-link --print-out-paths --impure --expr "
    let
      flake = builtins.getFlake (toString $repo);
      pkgs = flake.inputs.nixpkgs.legacyPackages.x86_64-linux;
    in
    import $repo/tests/apk.nix { inherit pkgs; inherit (flake.lib.nix) sdk tools; } { name = \"junit-$module\"; src = $dir/src; }")
  framework=$(nix build --no-link --print-out-paths "$repo#framework")/lib/java/dex/android_translation_layer
  python3 -I "$tools/session.py" junit "$module" "${3:-60}" "$out/session.json"
  run_apk "$apk" "$out/session.json" "$out" "$framework/test_runner.jar"
  tr -d '\r\000' < "$out/art.log" > "$out/tv.txt"
  python3 -I "$repo/tests/junit/compare.py" compare "$dir/expected.txt" "$out/tv.txt" --no-exceptions
}

probe_apk() {
  nix build --no-link --print-out-paths --impure --expr "
    let
      flake = builtins.getFlake (toString $repo);
      pkgs = flake.inputs.nixpkgs.legacyPackages.x86_64-linux;
    in
    import $repo/tests/apk.nix { inherit pkgs; inherit (flake.lib.nix) sdk tools; } { name = \"probe\"; src = $repo/devtools/tv/probe; }"
}

run_probe() {
  out=$(realpath -m "$1")
  run_apk "$(probe_apk)" "$tools/probe/session.json" "$out" "${@:2}"
  tr -d '\r\000' < "$out/art.log" | grep -a 'atlprobe: ' | tee "$out/probe.txt"
}

run_apk() {
  site=${ATLTV_SITE:-}
  apk=$(realpath "$1")
  session=$(realpath "$2")
  out=$(realpath -m "$3")
  files=()
  for file in "${@:4}"; do files+=("$(realpath "$file")"); done
  field() { python3 -I "$tools/session.py" field "$@"; }
  apk_name=$(field "$session" apk app.apk)
  name=${apk_name%.apk}
  export TMPDIR=${TMPDIR:-/var/tmp}
  mkdir -p "$out"

  variant=""
  [ "${DEBUG:-0}" = 0 ] || variant=.debug
  # Each evaluation of a dirty flake takes seconds, so the store paths of the same inputs come from a cache.
  key=$({
    git -C "$repo" rev-parse HEAD
    git -C "$repo" diff HEAD -- . ':!docs' ':!tests'
    git -C "$repo" ls-files -o --exclude-standard -z src nix src/host | (cd "$repo" && xargs -0 -r sha256sum)
    if [ -d "$site" ]; then git -C "$site" rev-parse HEAD; git -C "$site" diff HEAD; else echo "site $site"; fi
    printf '%s\n' "$apk" "$apk_name" "$variant" wrapper
    [ -z "${PROFILE:-}" ] || sha256sum < "$PROFILE"
  } | sha256sum | cut -c1-32)
  cache=${XDG_CACHE_HOME:-$HOME/.cache}/atltv/builds/$key
  if ! { [ -f "$cache/done" ] && xargs -a "$cache/paths" nix path-info > /dev/null 2>&1; }; then
    mkdir -p "$cache"
    build() { nix build --no-link --print-out-paths "$@"; }
    if [ -n "$site" ]; then nix eval --json "$site#lib.androidSite" > "$cache/site.json"; else echo '{}' > "$cache/site.json"; fi
    build "$repo#default" > "$cache/atl"
    case $apk in
      /nix/store/*) ;;
      *) apk=$(nix store add-file "$apk") ;;
    esac
    build --impure --expr "
      ((builtins.getFlake (toString $repo)).lib.wrap {
        name = \"$name\";
        package = \"$(nix shell --inputs-from "$repo" nixpkgs#aapt -c aapt2 dump packagename "$apk")\";
        apk = builtins.storePath \"$apk\";
        ${PROFILE:+profile = $(realpath "$PROFILE");}
      })$variant" > "$cache/wrapper"
    cat "$cache"/{atl,wrapper} > "$cache/paths"
    python3 -I -c 'import json, sys; print(json.load(open(sys.argv[1])).get("secrets", {}).get("file", ""))' "$cache/site.json" | grep . >> "$cache/paths" || true
    touch "$cache/done"
  fi
  tizenforge=$(command -v tizenforge || true)
  if [ -z "$tizenforge" ]; then
    [ -n "$site" ] || { echo "run.sh: put tizenforge on PATH" >&2; exit 1; }
    tizenforge=$(nix build --no-link --print-out-paths "$site#lib.androidSite.tizenforge")/bin/tizenforge
  fi
  atl=$(cat "$cache/atl")
  wrapper=$(cat "$cache/wrapper")
  # The package ID is the Android package name, see "Wrap an APK" in docs/architecture.md.
  package=$(basename "$(echo "$wrapper"/*.tpk)" .tpk)

  work=$(mktemp -d)
  cleanup() {
    chmod -R u+w "$work"
    rm -rf "$work"
  }
  trap cleanup EXIT
  trap 'exit 1' INT TERM
  stage=$work/stage
  mkdir -p "$stage"
  [ ${#files[@]} = 0 ] || cp --no-preserve=mode "${files[@]}" "$stage/"

  # All builds come before the lock, so the lock covers only the work on the TV. The second pass finds the builds in the cache.
  if [ "${TIZENFORGE_LOCK:-}" != "$PPID" ]; then
    cleanup
    trap - EXIT
    exec "$tizenforge" lock -- "$0" "${args[@]}"
  fi
  SECONDS=0
  tv() { timeout 120 "$tizenforge" exec "$1" | tr -d '\r'; }
  install_tpk() { timeout 900 "$tizenforge" install "$1" | tail -3; }
  # Tizen 4 and newer install packages in /opt/usr/apps; Tizen 3 exposes them in /opt/usr/home/owner/apps_rw.
  apps_root=$(tv "if [ -d /opt/usr/apps/io.github.tizenforge.atl ] || [ -d /opt/usr/apps/$package ]; then echo /opt/usr/apps; elif [ -d /opt/usr/home/owner/apps_rw ]; then echo /opt/usr/home/owner/apps_rw; elif [ -d /opt/usr/apps ]; then echo /opt/usr/apps; else echo /opt/usr/home/owner/apps_rw; fi")
  if [ "$apps_root" = /opt/usr/home/owner/apps_rw ]; then data_root=$apps_root; else data_root=/home/owner/apps_rw; fi
  atl_root=$apps_root/io.github.tizenforge.atl/shared/res
  data=$data_root/$package/data
  export ATLTV_data=$data ATLTV_app_dir=$apps_root/$package/res/app
  python3 -I "$tools/session.py" session "$session" "$stage/session.json" "$cache/site.json"
  # AndroidRunner is an obsolete test host with a runtime of its own, so the run removes it.
  tv "[ ! -d $apps_root/AndroidRunner ] || pkgcmd -u -t tpk -n AndroidRunner 2>&1 | tail -1"
  # The build-id comes from the package, so an install of the same build by another tool also counts.
  if [ "$(tv "cat $atl_root/build-id 2>/dev/null; true")" != "$(cat "$atl/unsigned/shared/res/build-id")" ]; then
    install_tpk "$atl/io.github.tizenforge.atl.tpk"
  fi
  if [ "$(tv "cat $data/stamp 2>/dev/null; true")" != "$wrapper" ]; then
    install_tpk "$wrapper/$package.tpk"
    tv "echo $wrapper > $data/stamp"
  fi
  staged=$(cd "$stage" && find . -type f -printf '%P\n' | sort)
  (cd "$stage" && md5sum $staged) | sort > "$work/local"
  tv "cd $data && md5sum $(echo $staged) 2>/dev/null; true" | sort > "$work/remote"
  changed=$(comm -23 "$work/local" "$work/remote" | awk '{print $2}')
  if [ -n "$changed" ]; then
    dirs=$(for file in $changed; do dirname "$file"; done | sort -u)
    tv "mkdir -p $(for folder in $dirs; do printf '%s/%s ' "$data" "$folder"; done)"
    for folder in $dirs; do
      names=$(for file in $changed; do [ "$(dirname "$file")" != "$folder" ] || basename "$file"; done)
      echo "push to $folder: $(echo $names)"
      (cd "$stage/$folder" && timeout 900 "$tizenforge" push $names "$data/$folder")
    done
    tv "chown -R owner:users $data"
  fi

  prepare=$(python3 -I "$tools/session.py" prepare "$session")
  tv "cd $data && mkdir -p app-data && $prepare && chown -R owner:users app-data"
  tv "cd $data && rm -f $package.log art.log && cut -d' ' -f1 /proc/uptime > launch.uptime && app_launcher -s $package" | tail -1
  timeout 900 "$tizenforge" exec "sleep 2; for i in \$(seq 1600); do app_launcher -r $package | grep -q 'result: running' || break; sleep 0.5 || sleep 1; done"
  tv "rm -f $data/session.json"
  tv "cat $data/launch.uptime" > "$out/launch.uptime" || echo "no launch.uptime" >&2
  rm -f "$out/art.log" "$out/host.log"
  # The log of the ATL host is <package>.log on the TV and host.log in the out folder.
  timeout 300 "$tizenforge" log "$package" --lines 100000000 | awk -v art="$out/art.log" -v host="$out/host.log" -v app="$package.log" '
    /^==> .* <==$/ { name = substr($0, 5, length($0) - 8); file = name == "art.log" ? art : name == app ? host : ""; next }
    file != "" { print > file }' || echo "tizenforge log $package failed" >&2
  for file in art.log host.log; do [ -f "$out/$file" ] || echo "no $file" >&2; done
  for file in $(tv "cd $data/app-data && ls capture-*.ppm 2>/dev/null; true"); do
    timeout 200 "$tizenforge" pull "$data/app-data/$file" "$out/$file" > /dev/null && magick "$out/$file" "$out/${file%.ppm}.png" && rm "$out/$file"
  done
  tv "rm -f $data/app-data/capture-*.ppm"
  for key in profile framework_profile; do
    profile=$(field "$session" $key "")
    [ -z "$profile" ] || timeout 200 "$tizenforge" pull "$data/app-data/$profile" "$out/$profile" > /dev/null || echo "no $profile" >&2
  done
  grep -a -E "fps in|media: |exception|CRITICAL" "$out/art.log" || true
  start_times "$out" || true
  echo "TV run: $SECONDS s from the lock to the last pull"
}

command=${1:-}
[ $# = 0 ] || shift
case $command in
  app | apk | junit | profile | probe) "run_$command" "$@" ;;
  times) start_times "$@" ;;
  emu | compare) exec python3 -I "$tools/session.py" "$command" "$@" ;;
  *)
    sed -n '2,/^set /p' "$0" | sed '$d' >&2
    exit 2
    ;;
esac
