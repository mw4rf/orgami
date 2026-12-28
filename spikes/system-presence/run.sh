#!/bin/sh
# System presence spike (M0-T12). See README.md. POSIX sh, macOS on Apple Silicon.
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd -P)
root=$(CDPATH='' cd -- "$here/../.." && pwd -P)
identifier=invalid.placeholder.orgami.presence
variants='baseline native awt'

usage() {
  cat >&2 <<'EOF'
Usage: spikes/system-presence/run.sh build <directory>
       spikes/system-presence/run.sh <command> <directory> --i-am-at-the-screen

build shows nothing: it compiles the three variants (baseline, native, awt), packages them in
<directory> and prints their modules and sizes. It starts none of them.

Every other command starts the prototypes, which appear on the screen:
  train     start each image once to write its AOT cache; needed once after build
  manual    start the native image for ten minutes, for the checklist of README.md
  request-permission
            start the native image and let macOS ask, once, whether it may notify
  check     start each image by itself: window closed, Quit, no clean-up, no bundle
  hardened  start a copy of the native image signed with the hardened runtime
  measure   start each image eleven times and print the time to the first frame

Only the subdirectory system-presence-spike of <directory> is written, and replaced by build.
request-permission also leaves the file permission-requested in <directory>.
EOF
  exit 2
}

[ $# -ge 2 ] || usage
command=$1
[ -d "$2" ] || { echo "not a directory: $2" >&2; exit 1; }
work=$(CDPATH='' cd -- "$2" && pwd -P)/system-presence-spike
starts=10
consent=--i-am-at-the-screen
home=${JAVA_HOME:-$(/usr/libexec/java_home -v 25)}
if [ "$command" != build ]; then
  cat <<'EOF'
This command shows on this screen: a window, in most cases a menu-bar item and a small capture
window that comes to the front, and with "request-permission" or "manual" possibly a macOS question
about notifications, then a notification. It registers control-option-command-O while it runs.
EOF
  [ "${3-}" = "$consent" ] || { echo "Nothing started: add $consent to go on." >&2; exit 2; }
fi
title() { printf '\n== %s\n' "$*"; }
app() { echo "$work/$1/presence-$1.app"; }
launcher() { echo "$(app "$1")/Contents/MacOS/presence-$1"; }

main_of() {
  case $1 in baseline) echo BaselineMain ;; native) echo NativeMain ;; awt) echo AwtMain ;; esac
}

# Follows app/packaging/packaging.gradle.kts, step by step.
build_jmods() {
  version=$(sed -n 's/^javafx = "\(.*\)"$/\1/p' "$root/gradle/libs.versions.toml")
  cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.openjfx
  mkdir -p "$work/jars" "$work/jmods"
  for module in base graphics controls; do
    name=javafx-$module-$version-mac-aarch64
    jar=$(find "$cache/javafx-$module/$version" -name "$name.jar" | head -n 1)
    [ -n "$jar" ] || { echo "not in the Gradle cache: $name.jar; run ./og check first" >&2; exit 1; }
    cp "$jar" "$work/jars/"
    mkdir -p "$work/unpacked/$module" "$work/libraries/$module"
    unzip -q "$jar" -d "$work/unpacked/$module"
    rm -f "$work/unpacked/$module/META-INF/MANIFEST.MF"
    find "$work/unpacked/$module" -name '*.dylib' -exec mv {} "$work/libraries/$module/" \;
    "$home/bin/jmod" create --class-path "$work/unpacked/$module" \
      --libs "$work/libraries/$module" "$work/jmods/$name.jmod"
  done
}

build_variant() {
  variant=$1
  dir=$work/$variant
  image=$(app "$variant")
  main=presence.$(main_of "$variant")
  mkdir -p "$dir/source" "$dir/classes"
  requires='requires javafx.controls;'
  native_access=javafx.graphics
  case $variant in
    baseline) sources='BaselineMain' ;;
    awt) sources='AwtMain'; requires="$requires requires java.desktop;" ;;
    native)
      sources='NativeMain ObjC Callbacks StatusItem HotKey Notifications'
      native_access=javafx.graphics,orgami.presence
      ;;
  esac
  for source in Shell Options Presence $sources; do cp "$here/$source.java" "$dir/source/"; done
  echo "module orgami.presence { $requires }" >"$dir/source/module-info.java"
  "$home/bin/javac" --release 25 -Xlint:all -Werror -d "$dir/classes" \
    --module-path "$work/jars" "$dir/source"/*.java
  modules=$("$home/bin/jdeps" --multi-release base --print-module-deps --ignore-missing-deps \
    --module-path "$work/jars" "$dir/classes" "$work/jars"/*.jar)
  "$home/bin/jlink" --module-path "$dir/classes:$work/jmods" \
    --add-modules "orgami.presence,$modules" --strip-debug --no-header-files --no-man-pages \
    --output "$dir/runtime"
  suffix=
  [ "$variant" = native ] || suffix=.$variant
  "$home/bin/jpackage" --type app-image --name "presence-$variant" --app-version 1.0 \
    --mac-package-identifier "$identifier$suffix" --runtime-image "$dir/runtime" \
    --module "orgami.presence/$main" --java-options "--enable-native-access=$native_access" \
    --java-options -XX:+VerifySharedSpaces --dest "$dir"
  title "$variant"
  echo "modules: $("$dir/runtime/bin/java" --list-modules | sed 's/@.*//' | tr '\n' ' ')"
  du -sk "$dir/runtime" "$image" | sed "s|$work/||"
}

build() {
  rm -rf "$work"
  mkdir -p "$work"
  build_jmods
  for variant in $variants; do build_variant "$variant"; done
}

train() {
  for variant in $variants; do
    image=$(app "$variant")
    cache=$image/Contents/app/presence.aot
    [ ! -f "$cache" ] || { echo "$variant: already trained"; continue; }
    JAVA_TOOL_OPTIONS="\"-XX:AOTCacheOutput=$cache\"" \
      "$(launcher "$variant")" "$consent" --close-after=3 >"$work/$variant/training.txt" 2>&1
    [ -f "$cache" ] || { cat "$work/$variant/training.txt" >&2; exit 1; }
    printf 'java-options=-XX:AOTCache=$APPDIR/presence.aot\n' \
      >>"$image/Contents/app/presence-$variant.cfg"
    codesign --force --sign - "$image"
    codesign --verify --deep --strict "$image"
    du -sk "$cache" "$image" | sed "s|$work/||"
  done
}

# Runs a launcher in the background, waits for it, and reports how it ended.
run() {
  program=$1
  shift
  "$program" "$@" "$consent" >"$work/output.txt" 2>&1 &
  pid=$!
  if [ -n "${while_running-}" ]; then sleep 5; $while_running "$pid"; fi
  status=0
  wait "$pid" || status=$?
  cat "$work/output.txt"
  if kill -0 "$pid" 2>/dev/null; then alive=yes; else alive=no; fi
  echo "exit status=$status (3: did not end by itself) process left=$alive"
}

libraries() {
  echo "-- AWT libraries loaded: $(lsof -p "$1" 2>/dev/null | grep -oE 'lib(awt|font|mlib|lcms|java2d)[a-z_]*\.dylib' | sort -u | tr '\n' ' ')"
  echo "-- resident KB, threads: $(ps -o rss= -p "$1") $(ps -M -p "$1" | tail -n +2 | wc -l)"
}

check() {
  for variant in $variants; do
    title "$variant: the close button of the window"
    while_running=libraries run "$(launcher "$variant")" --close-after=8 --limit=20
  done
  title 'awt: window closed, icon left in place'
  run "$(launcher awt)" --close-after=4 --limit=20 --no-clean-up
  title 'native: window closed, nothing removed first'
  run "$(launcher native)" --close-after=4 --limit=20 --no-clean-up
  title 'native: Quit'
  run "$(launcher native)" --quit-after=4 --limit=20
  title 'native: without a bundle (plain runtime, module path)'
  run "$work/native/runtime/bin/java" \
    --enable-native-access=javafx.graphics,orgami.presence \
    -m orgami.presence/presence.NativeMain --close-after=4 --limit=20
}

hardened() {
  copy=$work/hardened
  rm -rf "$copy"
  mkdir -p "$copy"
  image=$copy/presence-native.app
  cp -R "$(app native)" "$image"
  title 'hardened runtime, no entitlement'
  sign_hardened
  run "$image/Contents/MacOS/presence-native" --close-after=4 --limit=20
  for set in 'allow-jit' 'allow-jit disable-library-validation' \
    'allow-jit allow-unsigned-executable-memory disable-library-validation'; do
    title "hardened runtime, $set"
    {
      echo '<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict>'
      for key in $set; do echo "<key>com.apple.security.cs.$key</key><true/>"; done
      echo '</dict></plist>'
    } >"$copy/entitlements.plist"
    sign_hardened --entitlements "$copy/entitlements.plist"
    run "$image/Contents/MacOS/presence-native" --close-after=4 --limit=20
  done
}

sign_hardened() {
  find "$image/Contents/runtime" -type f \( -name '*.dylib' -o -perm -u+x \) \
    -exec codesign --force --options runtime --sign - "$@" {} + 2>/dev/null
  codesign --force --options runtime --sign - "$@" "$image/Contents/runtime" 2>/dev/null
  codesign --force --options runtime --sign - "$@" "$image"
  codesign --display --verbose=2 "$image" 2>&1 | grep -E 'flags|Signature'
}

measure() {
  i=0
  : >"$work/measure.txt"
  while [ "$i" -le "$starts" ]; do
    for variant in $variants; do
      "$(launcher "$variant")" "$consent" --close-after=1 --limit=20 2>&1 |
        sed -n "s/^presence: \([a-z-]*-ms=.*\)/$i $variant \1/p" >>"$work/measure.txt"
    done
    i=$((i + 1))
  done
  # The first start of each image is not counted.
  for variant in $variants; do
    for figure in first-frame-ms prepare-ms install-ms; do
      sed -n "s/^[1-9][0-9]* $variant $figure=//p" "$work/measure.txt" | sort -n |
        awk -v name="$variant $figure" '{ v[NR] = $1 } END { if (NR) printf "%s median %s (%s to %s), n=%d\n",
          name, (v[int((NR + 1) / 2)] + v[int(NR / 2) + 1]) / 2, v[1], v[NR], NR }'
    done
  done
}

request_permission() {
  marker=$(dirname "$work")/permission-requested
  [ ! -e "$marker" ] || { echo "already requested once: $marker" >&2; exit 1; }
  date >"$marker"
  # Through Launch Services, as a double click does.
  open -n -W --stdout "$work/permission.txt" --stderr "$work/permission.txt" "$(app native)" \
    --args "$consent" --request-permission --close-after=30 --limit=40
  cat "$work/permission.txt"
}

case $command in
  build | train | check | hardened | measure) $command ;;
  request-permission) request_permission ;;
  manual) "$(launcher native)" "$consent" --limit=600 ;;
  *) usage ;;
esac
