#!/bin/sh
# Time from process start to first rendered frame, in three conditions (plan/PACKAGING.md §4).
# Called by ./og package measure [runs].
#
# Every run is a new process. The conditions alternate, so that a change of load or of clock speed
# touches all three. One run of each is discarded first: it reads the files into the file cache and
# lets macOS check the signatures of new binaries. The figures are thus "new process, warm files".
set -eu

runs=$1 java=$2 module_path=$3 main=$4 no_cache=$5 with_cache=$6

fail() {
  echo "measure-startup: $*" >&2
  exit 1
}

case $runs in
  '' | *[!0-9]* | 0*) fail "not a number of runs: $runs" ;;
esac
[ -x "$no_cache" ] && [ -x "$with_cache" ] || fail "no application image; run ./og package first"

results=$(mktemp -d)
trap 'rm -rf "${results:?}"' EXIT

start() {
  case $1 in
    jvm)
      "$java" --enable-native-access=javafx.graphics --module-path "$module_path" \
        --module "$main" --smoke
      ;;
    image) "$no_cache" --smoke ;;
    cache) "$with_cache" --smoke ;;
  esac
}

# Runs one condition and prints its figure.
measure() {
  start "$1" >"$results/output" 2>&1 || fail "$1 failed: $(cat "$results/output")"
  sed -n 's/^smoke: .* first-frame-ms=\([0-9]*\)$/\1/p' "$results/output"
}

report() {
  sort -n "$results/$1" | awk -v name="$2" -v values="$(tr '\n' ' ' <"$results/$1")" '
    { v[NR] = $1 }
    END {
      median = NR % 2 ? v[(NR + 1) / 2] : (v[NR / 2] + v[NR / 2 + 1]) / 2
      printf "%-28s %7.1f %5d %5d   %s\n", name, median, v[1], v[NR], values
    }'
}

for condition in jvm image cache; do
  measure "$condition" >/dev/null
done
i=0
while [ "$i" -lt "$runs" ]; do
  for condition in jvm image cache; do
    measure "$condition" >>"$results/$condition"
  done
  i=$((i + 1))
done

# JavaFX reports these errors when macOS has no active display to synchronise with.
if grep -q CVDisplayLink "$results/output"; then
  display="none active (CVDisplayLink errors)"
else
  display="active"
fi
if ioreg -n Root -d1 | grep -q '"IOConsoleLocked" = Yes'; then locked=yes; else locked=no; fi
echo "host: $(sysctl -n machdep.cpu.brand_string), macOS $(sw_vers -productVersion)"
echo "display: $display; session locked: $locked; load: $(sysctl -n vm.loadavg)"
echo "first-frame-ms, $runs runs per condition, alternating, one discarded run each"
printf '%-28s %7s %5s %5s   %s\n' condition median min max values
report jvm "plain JVM, module path"
report image "packaged, cache missing"
report cache "packaged, with cache"
