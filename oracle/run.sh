#!/bin/sh
# Emacs oracle (plan/TESTING.md §4, oracle/README.md). Run it through ./og oracle.
#
# Emacs works on copies in a temporary directory, which is also its home: it receives neither the
# environment of the user nor the path of the repository. Only this script writes to the repository.
#
# Exit status: 0 no difference, 1 differences, 2 usage, 3 the oracle could not run.
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd -P)
caller=$(pwd -P)

usage() {
  cat <<'EOF'
Usage: ./og oracle [--update]

  Regenerates the expectations with Emacs and compares them with the committed files.

  --update   replace the committed files with what Emacs produced

  ORGAMI_EMACS     Emacs to run, a name or a path (default: emacs on PATH)
  ORGAMI_ORG_LISP  directory of another Org to load, the one that holds org.el
                   (default: the Org shipped with that Emacs)
  ORGAMI_ORACLE_JOBS
                   number of Emacs processes at once (default: one per processor, 8 at most)
EOF
}

die() {
  echo "oracle: $*" >&2
  exit 3
}

update=false
case $#:${1-} in
  0:) ;;
  1:--update) update=true ;;
  1:-h | 1:--help)
    usage
    exit 0
    ;;
  *)
    usage >&2
    exit 2
    ;;
esac

emacs=$(command -v -- "${ORGAMI_EMACS:-emacs}") ||
  die "Emacs not found: ${ORGAMI_EMACS:-emacs}. Install it or set ORGAMI_EMACS (oracle/README.md)."
case $emacs in
  /*) ;;
  */*) emacs=$caller/$emacs ;;
  *) die "not a program: $emacs" ;;
esac

org_lisp=${ORGAMI_ORG_LISP:-}
if [ -n "$org_lisp" ]; then
  org_lisp=$(CDPATH='' cd -- "$org_lisp" && pwd -P) || die "no such directory: $ORGAMI_ORG_LISP"
  [ -f "$org_lisp/org.el" ] || die "no org.el in $org_lisp"
fi

work=$(mktemp -d "${TMPDIR:-/tmp}/orgami-oracle.XXXXXX") || die "no temporary directory"
trap 'rm -rf -- "$work"' EXIT
trap 'exit 3' HUP INT TERM
work=$(CDPATH='' cd -- "$work" && pwd -P)

mkdir "$work/cases" "$work/profiles" "$work/out"
cp -R "$here/lisp" "$work/lisp"
cp "$here"/profiles/*.toml "$work/profiles/"
cp "$here/../fixtures/demo/preferences.toml" "$work/profiles/sample-preferences.toml"
for directory in "$here"/cases/*/; do
  [ -d "$directory" ] || die "no case in $here/cases"
  name=$(basename "$directory")
  # The other families have a layout of their own.
  case $name in
    syntax | agenda | links | tasks | attachments | groups) continue ;;
    *[!a-z0-9-]*) die "case names use a-z, 0-9 and hyphens only: $name" ;;
  esac
  mkdir "$work/cases/$name"
  cp "$directory/input.org" "$directory/case.el" "$work/cases/$name/" || die "incomplete case: $name"
  [ ! -d "$directory/files" ] || cp -R "$directory/files" "$work/cases/$name/files"
done

# Copies the Org files below a directory, keeping their relative paths.
copy_sources() {
  mkdir -p "$2"
  (cd "$1" && find . -type f -name '*.org' | sort) >"$work/sources.txt"
  while IFS= read -r file; do
    mkdir -p "$2/$(dirname "$file")"
    cp "$1/$file" "$2/$file"
  done <"$work/sources.txt"
}

syntax=$here/cases/syntax
copy_sources "$syntax" "$work/syntax"
copy_sources "$here/../fixtures" "$work/syntax/fixtures"
cp "$syntax/profiles.txt" "$work/syntax/"

agenda=$here/cases/agenda
copy_sources "$agenda" "$work/agenda"
copy_sources "$here/../fixtures" "$work/agenda/fixtures"
cp "$agenda/runs.el" "$work/agenda/"

links=$here/cases/links
copy_sources "$links" "$work/links"
copy_sources "$here/../fixtures/demo" "$work/links/demo"

tasks=$here/cases/tasks
copy_sources "$tasks" "$work/tasks"
cp "$tasks/runs.el" "$work/tasks/"

# Its workspaces are copied whole: Org looks for the attached files.
attachments=$here/cases/attachments
mkdir "$work/attachments"
for directory in "$attachments"/*/; do
  cp -R "${directory%/}" "$work/attachments/"
done

groups=$here/cases/groups
copy_sources "$groups" "$work/groups"
cp "$groups/runs.el" "$work/groups/"

# Starts Emacs on one action, in a new home. What it prints is shown only when it fails.
home=$work/home
run_emacs() {
  action=$*
  rm -rf -- "$home"
  mkdir "$home" "$home/.emacs.d" "$home/tmp"
  set -- -l "$work/lisp/orgami-oracle.el" -f orgami-oracle-main "$@"
  [ -z "$org_lisp" ] || set -- -L "$org_lisp" "$@"
  if ! (
    cd "$work" &&
      exec env -i HOME="$home" TMPDIR="$home/tmp" PATH=/usr/bin:/bin \
        LC_ALL=en_US.UTF-8 LANG=en_US.UTF-8 TZ=UTC USER=oracle LOGNAME=oracle TERM=dumb \
        "$emacs" -Q --batch --init-directory="$home/.emacs.d" "$@"
  ) </dev/null >"$home.log" 2>&1; then
    cat "$home.log" >&2
    die "Emacs failed: $emacs ($action)"
  fi
}

run_emacs test
run_emacs describe

# The runs are independent and take most of the time: they are dealt out to several shells, each
# with a home of its own. A shell stops at its first failure.
jobs=$(getconf _NPROCESSORS_ONLN 2>/dev/null) || jobs=1
[ "$jobs" -le 8 ] || jobs=8
jobs=${ORGAMI_ORACLE_JOBS:-$jobs}
job=0
pids=
while [ "$job" -lt "$jobs" ]; do
  (
    home=$work/home-$job
    awk -v jobs="$jobs" -v job="$job" 'NR % jobs == job' "$work/out/runs.txt" >"$work/runs-$job.txt"
    while read -r name profile; do
      run_emacs run "$name" "$profile"
    done <"$work/runs-$job.txt"
  ) &
  pids="$pids $!"
  job=$((job + 1))
done
failed=false
for pid in $pids; do
  wait "$pid" || failed=true
done
! $failed || exit 3

while read -r name profile; do
  raw=$work/out/raw/$name
  # The first profile gives expected.org; another one has a file of its own only if it differs.
  if [ ! -f "$work/cases/$name/expected.org" ]; then
    cp "$raw/$profile.org" "$work/cases/$name/expected.org"
  elif ! cmp -s "$raw/$profile.org" "$work/cases/$name/expected.org"; then
    cp "$raw/$profile.org" "$work/cases/$name/expected.$profile.org"
  fi
  # The files other than input.org, in the same way: expected/ and expected.<profile>/.
  [ -d "$raw/$profile" ] || continue
  if [ ! -d "$work/cases/$name/expected" ]; then
    cp -R "$raw/$profile" "$work/cases/$name/expected"
    continue
  fi
  for side in "$raw/$profile" "$work/cases/$name/expected"; do
    (cd "$side" && find . -type f | sort) >"$work/$(basename "$side").list"
  done
  cmp -s "$work/$profile.list" "$work/expected.list" ||
    die "the files of $name are not the same under each profile"
  while IFS= read -r file; do
    cmp -s "$raw/$profile/$file" "$work/cases/$name/expected/$file" && continue
    mkdir -p "$(dirname "$work/cases/$name/expected.$profile/$file")"
    cp "$raw/$profile/$file" "$work/cases/$name/expected.$profile/$file"
  done <"$work/expected.list"
done <"$work/out/runs.txt"
while read -r profile; do
  run_emacs syntax "$profile"
done <"$work/out/syntax-profiles.txt"
run_emacs agenda
run_emacs links
run_emacs tasks
run_emacs attachments
run_emacs groups

# Compares a produced file with the committed one, both possibly absent, and reports or replaces.
differences=0
compare() {
  produced=$1
  committed=$2
  label=oracle/${committed#"$here/"}
  if [ -f "$produced" ] && [ -f "$committed" ] && cmp -s "$produced" "$committed"; then
    return
  fi
  differences=$((differences + 1))
  if $update; then
    if [ -f "$produced" ]; then
      mkdir -p "$(dirname "$committed")"
      cp "$produced" "$committed"
      echo "written: $label"
    else
      rm -- "$committed"
      echo "removed: $label"
    fi
  elif [ ! -f "$committed" ]; then
    echo "EXPECTATION MISSING: $label"
  elif [ ! -f "$produced" ]; then
    echo "EXPECTATION OBSOLETE: $label is no longer produced"
  else
    echo "EXPECTATION DIFFERENCE: $label (- committed, + Emacs)"
    diff -u "$committed" "$produced" | sed 1,2d
  fi
}

compare "$work/out/org-defaults.txt" "$here/org-defaults.txt"
runs=0
for directory in "$work"/cases/*/; do
  name=$(basename "$directory")
  runs=$((runs + 1))
  # expected.org, expected.<profile>.org and the files below expected/ and expected.<profile>/,
  # produced or committed, once.
  for side in "$directory" "$here/cases/$name"; do
    (cd "$side" && find . -type f -path './expected*')
  done | sed 's|^\./||' | sort -u >"$work/expected.list"
  while IFS= read -r file; do
    compare "$directory$file" "$here/cases/$name/$file"
  done <"$work/expected.list"
done

# Every dump produced or committed, once.
for directory in "$work/out/syntax" "$syntax"; do
  (cd "$directory" && find . -type f \( -name '*.headlines' -o -name vocabulary.txt \))
done | sed 's|^\./||' | sort -u >"$work/dumps.txt"
dumps=0
while IFS= read -r file; do
  dumps=$((dumps + 1))
  compare "$work/out/syntax/$file" "$syntax/$file"
done <"$work/dumps.txt"

# The agenda family: the meaning of the entries and what the agenda lists.
for directory in "$work/out/agenda" "$agenda"; do
  (cd "$directory" && find . -type f \( -name '*.entries' -o -name '*.agenda' -o -name '*.habits' \
    -o -name '*.ical' \))
done | sed 's|^\./||' | sort -u >"$work/dumps.txt"
agenda_dumps=0
while IFS= read -r file; do
  agenda_dumps=$((agenda_dumps + 1))
  compare "$work/out/agenda/$file" "$agenda/$file"
done <"$work/dumps.txt"

# The links family: where each link leads.
for directory in "$work/out/links" "$links"; do
  (cd "$directory" && find . -type f \( -name '*.links' -o -name '*.places' \))
done | sed 's|^\./||' | sort -u >"$work/dumps.txt"
links_dumps=0
while IFS= read -r file; do
  links_dumps=$((links_dumps + 1))
  compare "$work/out/links/$file" "$links/$file"
done <"$work/dumps.txt"

# The tasks family: the stuck projects and the blocked tasks.
for directory in "$work/out/tasks" "$tasks"; do
  (cd "$directory" && find . -type f \( -name '*.stuck' -o -name '*.blocked' \))
done | sed 's|^\./||' | sort -u >"$work/dumps.txt"
tasks_dumps=0
while IFS= read -r file; do
  tasks_dumps=$((tasks_dumps + 1))
  compare "$work/out/tasks/$file" "$tasks/$file"
done <"$work/dumps.txt"

# The attachments family: the file of each attachment and the images that are shown.
for directory in "$work/out/attachments" "$attachments"; do
  (cd "$directory" && find . -type f -name '*.attachments')
done | sed 's|^\./||' | sort -u >"$work/dumps.txt"
attachments_dumps=0
while IFS= read -r file; do
  attachments_dumps=$((attachments_dumps + 1))
  compare "$work/out/attachments/$file" "$attachments/$file"
done <"$work/dumps.txt"

# The groups family: what a search for a group of tags finds.
for directory in "$work/out/groups" "$groups"; do
  (cd "$directory" && find . -type f -name '*.matches')
done | sed 's|^\./||' | sort -u >"$work/dumps.txt"
groups_dumps=0
while IFS= read -r file; do
  groups_dumps=$((groups_dumps + 1))
  compare "$work/out/groups/$file" "$groups/$file"
done <"$work/dumps.txt"
checked="$runs case(s), $dumps syntax dump(s), $agenda_dumps agenda dump(s)"
checked="$checked, $links_dumps links dump(s), $tasks_dumps tasks dump(s)"
checked="$checked, $attachments_dumps attachments dump(s) and $groups_dumps groups dump(s)"

if $update; then
  compare "$work/out/versions.txt" "$here/cases/versions.txt"
  echo "oracle: $checked regenerated, $differences file(s) changed"
  exit 0
fi

mismatch=false
if ! cmp -s "$work/out/versions.txt" "$here/cases/versions.txt"; then
  mismatch=true
  echo "VERSION MISMATCH: the committed files come from another build (- committed, + this one)"
  [ ! -f "$here/cases/versions.txt" ] ||
    diff -u "$here/cases/versions.txt" "$work/out/versions.txt" | sed 1,2d
fi

if [ "$differences" -gt 0 ]; then
  echo "oracle: $differences file(s) differ from what Emacs produces" >&2
  if $mismatch; then
    echo "oracle: the build differs too, so the change may come from Emacs or Org" >&2
  fi
  exit 1
fi
if $mismatch; then
  echo "oracle: $checked, no difference, but on another build (warning only)"
else
  echo "oracle: $checked, no difference"
fi
