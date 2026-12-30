#!/bin/sh
# Three figures of a start, in three conditions and on two workspaces (plan/PACKAGING.md §4): the
# time from the start of the process to the first rendered frame, the time to the loaded workspace
# with its first list rendered, and the resident memory once the application is at rest.
# Called by ./og package measure [runs].
#
# Every run is a new process. The conditions alternate, so that a change of load or of clock speed
# touches all three. One run of each is discarded first: it reads the files into the file cache and
# lets macOS check the signatures of new binaries. The figures are thus "new process, warm files".
#
# The application says when it is loaded, then stays until its standard input ends. The memory is
# what ps gives as the resident size (rss) of the process after a fixed time without any input. It
# counts the pages that the process shares with others, such as those of the system libraries.
#
# The build prepares the area, a directory with generated/ and sample/, each with data/ and home/
# (AotTraining.Area). Nothing is written elsewhere, and the home directory of the JVM is in it too.
#
# measure-startup.sh --self-test checks the reading of the output and the arithmetic, and starts
# nothing.
set -eu

fail() {
  echo "measure-startup: $*" >&2
  exit 1
}

# --- What the application prints ----------------------------------------------

# Prints the number of a field in the output of one run: first-frame-ms, loaded-ms, entries.
# There must be one line for the first frame, then one for the loaded workspace.
field() {
  awk -v name="$1" '
    /^smoke: / {
      lines++
      if (lines == 1 && $0 !~ /^smoke: javafx=.* first-frame-ms=[0-9]+$/) bad = 1
      if (lines == 2 && $0 !~ /^smoke: loaded files=[0-9]+ entries=[0-9]+ rows=[0-9]+ loaded-ms=[0-9]+$/) bad = 1
      for (i = 1; i <= NF; i++) if (index($i, name "=") == 1) value = substr($i, length(name) + 2)
    }
    END {
      if (bad || lines != 2 || value !~ /^[0-9]+$/) exit 1
      print value
    }' "$2"
}

# --- Figures ------------------------------------------------------------------

# Prints "median unit (minimum to maximum)" of a file with one number a line. The numbers are divided
# by $3 first. The median of an even number of runs is between the two in the middle.
summary() {
  sort -n "$1" | awk -v unit="$2" -v divisor="$3" '
    { v[NR] = $1 / divisor }
    function text(value) { return value == int(value) ? value "" : sprintf("%.1f", value) }
    END {
      if (NR == 0) exit 1
      median = NR % 2 ? v[(NR + 1) / 2] : (v[NR / 2] + v[NR / 2 + 1]) / 2
      if (divisor != 1) printf "%.0f %s (%.0f to %.0f)\n", median, unit, v[1], v[NR]
      else printf "%s %s (%d to %d)\n", text(median), unit, v[1], v[NR]
    }'
}

# Prints the row of a workspace and a condition, from the files $3.first, $3.loaded and $3.memory.
row() {
  first=$(summary "$3.first" ms 1)
  loaded=$(summary "$3.loaded" ms 1)
  memory=$(summary "$3.memory" MB 1024) # ps counts in units of 1024 bytes.
  printf '| %s | %s | %s | %s | %s |\n' "$1" "$2" "$first" "$loaded" "$memory"
}

heading() {
  echo '| Workspace | Condition | First frame | Workspace loaded | Memory |'
  echo '|---|---|---|---|---|'
}

self_test() {
  directory=$1
  expect() {
    [ "$2" = "$3" ] || fail "self-test, $1: expected '$2', got '$3'"
  }
  first='smoke: javafx=27 java=25+36 scheme=LIGHT stage=EXTENDED first-frame-ms=444'
  loaded='smoke: loaded files=200 entries=18181 rows=37 loaded-ms=1502'
  output=$directory/recorded
  printf '%s\n' 'Picked up JAVA_TOOL_OPTIONS: -Da=b' "$first" 'WARNING: first-frame-ms=9' \
    "$loaded" >"$output"
  expect 'first frame' 444 "$(field first-frame-ms "$output")"
  expect 'loaded' 1502 "$(field loaded-ms "$output")"
  expect 'entries' 18181 "$(field entries "$output")"
  refused() {
    shift
    printf '%s\n' "$@" >"$output"
    if field loaded-ms "$output" >/dev/null; then fail "self-test: accepted $*"; fi
  }
  refused 'no loaded line' "$first"
  refused 'no first frame' "$loaded"
  refused 'wrong order' "$loaded" "$first"
  refused 'a line twice' "$first" "$loaded" "$loaded"
  refused 'a time that is no number' "$first" "${loaded}x"

  printf '%s\n' 458 437 444 >"$directory/one.first"
  printf '%s\n' 1502 900 1100 1401 >"$directory/one.loaded"
  printf '%s\n' 307200 204800 512000 >"$directory/one.memory"
  expect 'odd number of runs' '444 ms (437 to 458)' "$(summary "$directory/one.first" ms 1)"
  expect 'even number of runs' '1250.5 ms (900 to 1502)' "$(summary "$directory/one.loaded" ms 1)"
  expect 'memory' '300 MB (200 to 500)' "$(summary "$directory/one.memory" MB 1024)"
  # As numbers, not as text.
  printf '%s\n' 1000 99 >"$directory/two"
  expect 'order' '549.5 ms (99 to 1000)' "$(summary "$directory/two" ms 1)"
  : >"$directory/none"
  if summary "$directory/none" ms 1 >/dev/null; then fail 'self-test: a median of nothing'; fi
  expect 'row' \
    '| Sample | Plain | 444 ms (437 to 458) | 1250.5 ms (900 to 1502) | 300 MB (200 to 500) |' \
    "$(row Sample Plain "$directory/one")"
  expect 'heading' "$(row a b "$directory/one" | tr -dc '|' | wc -c)" \
    "$(heading | head -n 1 | tr -dc '|' | wc -c)"
  echo 'measure-startup: self-test passed'
}

if [ "${1-}" = --self-test ]; then
  results=$(mktemp -d)
  trap 'rm -rf "${results:?}"' EXIT
  self_test "$results"
  exit 0
fi

# --- Runs ---------------------------------------------------------------------

[ $# -eq 8 ] || fail 'expected: runs quiet-seconds area java module-path main launcher launcher'
runs=$1 quiet=$2 area=$3 java=$4 module_path=$5 main=$6 no_cache=$7 with_cache=$8

case $runs in
  '' | *[!0-9]* | 0*) fail "not a number of runs: $runs" ;;
esac
[ -x "$no_cache" ] && [ -x "$with_cache" ] || fail "no application image; run ./og package first"

results=$area/results
output=$results/output
mkdir "$results" "$area/user"
mkfifo "$results/input"
trap 'rm -f "$results/input"' EXIT

# The application takes ~ from its area; this is for the JVM and for JavaFX, which unpacks its
# libraries in the home directory. The launchers take no option for the JVM.
JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }\"-Duser.home=$area/user\""
export JAVA_TOOL_OPTIONS

# Replaces the shell that calls it, so that its process is that of the application.
start() {
  case $1 in
    jvm)
      exec "$java" --enable-native-access=javafx.graphics,orgami.app \
        --module-path "$module_path" --module "$main" --smoke --area "$2"
      ;;
    image) exec "$no_cache" --smoke --area "$2" ;;
    cache) exec "$with_cache" --smoke --area "$2" ;;
  esac
}

# Runs the workspace $1 in the condition $2 and adds the three figures to the files of $3.
measure() {
  (start "$2" "$area/$1" <"$results/input" >"$output" 2>&1) &
  process=$!
  exec 3>"$results/input"
  # The application ends by itself if nothing comes (SmokeCheck.startWatchdog).
  until grep -q '^smoke: loaded ' "$output"; do
    kill -0 "$process" 2>/dev/null || fail "$2 failed on $1: $(cat "$output")"
    sleep 0.2
  done
  sleep "$quiet"
  memory=$(ps -o rss= -p "$process") || fail "$2 ended too early on $1: $(cat "$output")"
  exec 3>&-
  wait "$process" || fail "$2 failed at its end on $1: $(cat "$output")"
  first=$(field first-frame-ms "$output") && loaded=$(field loaded-ms "$output") ||
    fail "$2 on $1, unexpected output: $(cat "$output")"
  echo "$first" >>"$3.first"
  echo "$loaded" >>"$3.loaded"
  echo "$((memory))" >>"$3.memory"
}

# Prints the size of the workspace $1 after its name $2. The entries are those of the last run.
size() {
  org=$area/$1/home/org
  files=$(find "$org" -name '*.org' | wc -l)
  lines=$(find "$org" -name '*.org' -exec cat {} + | wc -l)
  bytes=$(find "$org" -name '*.org' -exec cat {} + | wc -c)
  echo "$2: $((files)) files, $(cat "$results/$1.entries") entries, $((lines)) lines, $((bytes)) bytes"
}

for workspace in generated sample; do
  for condition in jvm image cache; do
    measure "$workspace" "$condition" "$results/discarded"
  done
  i=0
  while [ "$i" -lt "$runs" ]; do
    for condition in jvm image cache; do
      measure "$workspace" "$condition" "$results/$workspace.$condition"
    done
    i=$((i + 1))
  done
  field entries "$output" >"$results/$workspace.entries"
done

# --- Report -------------------------------------------------------------------

# JavaFX reports these errors when macOS has no active display to synchronise with.
if grep -q CVDisplayLink "$output"; then
  display="none active (CVDisplayLink errors)"
else
  display="active"
fi
if ioreg -n Root -d1 | grep -q '"IOConsoleLocked" = Yes'; then locked=yes; else locked=no; fi
echo "Host: $(sysctl -n machdep.cpu.brand_string), macOS $(sw_vers -productVersion)"
echo "Display: $display; session locked: $locked; load: $(sysctl -n vm.loadavg)"
size generated Generated
size sample Sample
echo "Median (minimum to maximum) of $runs new processes per row, conditions alternating, after one"
echo "discarded process each; memory: ps -o rss=, $quiet s after the workspace is loaded"
echo
heading
for workspace in generated sample; do
  case $workspace in
    generated) name=Generated ;;
    sample) name=Sample ;;
  esac
  row "$name" "Plain JVM, module path" "$results/$workspace.jvm"
  row "$name" "Application image, cache missing" "$results/$workspace.image"
  row "$name" "Application image, with cache" "$results/$workspace.cache"
done
echo
echo "Every run, in order (ms, ms, units of 1024 bytes):"
for workspace in generated sample; do
  for condition in jvm image cache; do
    for figure in first loaded memory; do
      echo "$workspace $condition $figure: $(tr '\n' ' ' <"$results/$workspace.$condition.$figure")"
    done
  done
done
