#!/bin/sh
# File-watching spike (M0-T08). See README.md. POSIX sh.
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd -P)

usage() {
  cat >&2 <<'EOF'
Usage: spikes/file-watching/run.sh [options] <latency|idle|probe|watch|all> <empty-directory>

  -n <count>       repetitions per latency scenario (default 30)
  -t <seconds>     length of the idle measurement, or of watch (default 60)
  -s <names>       comma-separated latency scenarios, or probe case numbers (default all)
  -m <names>       comma-separated mechanisms (default all)
  -l <directory>   directory holding the jars of the library candidate (default: not measured)
  -w <directory>   work directory for classes and scratch files (default: a new temporary one)

The measurements write only inside a subdirectory they create in <empty-directory>, and remove it.
watch writes nothing: it prints what others change in the directory.
EOF
  exit 2
}

count=30 seconds=60 scenarios=all mechanisms=all library='' work=''
while getopts n:t:s:m:l:w: option; do
  case $option in
    n) count=$OPTARG ;;
    t) seconds=$OPTARG ;;
    s) scenarios=$OPTARG ;;
    m) mechanisms=$OPTARG ;;
    l) library=$OPTARG ;;
    w) work=$OPTARG ;;
    *) usage ;;
  esac
done
shift $((OPTIND - 1))
[ $# -eq 2 ] || usage
command=$1
directory=$2

[ -d "$directory" ] || { echo "not a directory: $directory" >&2; exit 1; }
[ -z "$(ls -A "$directory")" ] || { echo "not empty, refused: $directory" >&2; exit 1; }
directory=$(CDPATH='' cd -- "$directory" && pwd -P)

if [ -z "$work" ]; then
  work=$(mktemp -d "${TMPDIR:-/tmp}/file-watching.XXXXXX")
  trap 'rm -rf "$work"' EXIT
fi
mkdir -p "$work/classes" "$work/home" "$work/jna"
work=$(CDPATH='' cd -- "$work" && pwd -P)

class_path=$work/classes
main=Bench
if [ -n "$library" ]; then
  main=LibraryDetector
  for jar in "$library"/*.jar; do
    class_path=$class_path:$jar
  done
fi
for source in "$here"/*.java; do
  [ "${source##*/}" = LibraryDetector.java ] && [ -z "$library" ] && continue
  set -- "$@" "$source"
done
shift 2
javac --release 25 -Xlint:all,-classfile,-processing,-restricted,-path,-try -XDignore.symbol.file -d "$work/classes" \
  -cp "$class_path" "$@"

bench() {
  java --enable-native-access=ALL-UNNAMED -Dspike.home="$work/home" -Djna.tmpdir="$work/jna" \
    -Dorg.slf4j.simpleLogger.defaultLogLevel=error -cp "$class_path" "$main" "$@"
}

latency() { bench latency "$directory" "$count" "$scenarios" "$mechanisms"; }
idle() {
  if [ "$mechanisms" = all ]; then
    names="none $(bench names)"
  else
    names=$(echo "$mechanisms" | tr , ' ')
  fi
  for name in $names; do
    bench idle "$directory" "$seconds" "$name"
  done
}
probe() { bench probe "$directory" "$scenarios"; }
watch() { bench watch "$directory" "$seconds" "$mechanisms"; }

java -version 2>&1 | sed -n 2p
case $command in
  latency) latency ;;
  idle) idle ;;
  probe) probe ;;
  watch) watch ;;
  all) latency; idle; probe ;;
  *) usage ;;
esac
