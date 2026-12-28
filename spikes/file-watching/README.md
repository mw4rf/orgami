# File-watching spike (M0-T08, DEC-024)

Programs that measure how fast, and at what cost, several mechanisms notice a change in a
directory of 200 files on macOS. They are not part of the build: `./og check` does not compile
them, nothing in the modules depends on them, and no library they try is a dependency of orgami.
The finding itself is recorded in `plan/DECISIONS.md` (DEC-024).

## Running

Needed: macOS, a JDK 25 whose `java` and `javac` are on the path; `emacs` and `git` for the
scenarios that use them (skipped when absent).

```
mkdir /tmp/watch-me
spikes/file-watching/run.sh latency /tmp/watch-me     # about 35 minutes
spikes/file-watching/run.sh idle    /tmp/watch-me     # about 75 seconds per mechanism
spikes/file-watching/run.sh probe   /tmp/watch-me     # about 4 minutes
spikes/file-watching/run.sh all     /tmp/watch-me
spikes/file-watching/run.sh -n 5 -s write,rename -m poll-1000,fsevents-hint-50 latency /tmp/watch-me
```

`run.sh` without arguments lists the options. The directory must exist and be empty: the script
refuses any other. The programs work in a subdirectory `file-watching-spike-<pid>` that they
create there and remove at the end. If a run is interrupted, delete that subdirectory by hand.
Classes and scratch files go to a temporary directory, removed at the end (`-w` to keep one).
The files hold invented text, are named `note-NNN.txt`, and only names, counts and durations are
printed.

### In a cloud-synchronised folder (owner)

This case was left to the owner of the synchronised account. Create an **empty** folder inside the
synchronised location and give it to the script, for example:

```
spikes/file-watching/run.sh -n 10 latency "<synchronised location>/watch-spike"
spikes/file-watching/run.sh -s 1,2,3,4,5,6 probe "<synchronised location>/watch-spike"
```

Keep the `-s 1,2,3,4,5,6` selection there: without it `probe` also runs its two storm cases,
which create more than 65,000 small files. With these commands the client will upload and then
delete a few hundred small files. macOS may ask whether the
terminal can access the folder. These two show how changes made on this Mac are noticed there. For
changes arriving from another device, start the command below on the empty folder, then create,
edit and delete a file in it from that device; every notification is printed with its time:

```
spikes/file-watching/run.sh -t 300 -m poll-1000,watchservice,fsevents-0,fsevents-hint-50 \
  watch "<synchronised location>/watch-spike"
```

### With the library candidate

`LibraryDetector.java` is compiled only with `-l <directory>`, a directory outside the repository
holding these jars from Maven Central: `io.methvin:directory-watcher:0.19.1`,
`net.java.dev.jna:jna:5.16.0`, `org.slf4j:slf4j-api:1.7.36`.

## Mechanisms

| Name | What it is |
|---|---|
| `poll-250` … `poll-5000` | Size, modification time and inode of every file, every so many milliseconds |
| `watchservice`, `watchservice-high` | JDK `WatchService`, plain and with the deprecated high-sensitivity modifier |
| `fsevents-0`, `-50`, `-500` | FSEvents with file-level events and a Java call-back; the number is the latency argument in milliseconds, with the "no defer" flag |
| `fsevents-hint-0`, `-50` | FSEvents with directory-level events, used only to trigger the same comparison as polling |
| `kqueue-files` | kqueue on the directory and on every file |
| `kqueue-dir` | kqueue on the directory only |
| `library`, `library-nohash` | The library candidate with and without content hashing |

## Method

- **Latency.** All mechanisms watch the same directory from one JVM, so that they see the very
  same change. Before each change the program sleeps for a random time of up to 5.3 s, so that
  timers are met at a random phase. The first three changes are not counted. The clock is
  `System.nanoTime()`, read just before the call that makes the change (open for writing, rename,
  delete) and on entry to the notification; the operation itself is therefore included. For Emacs
  and Git, which run in another process, the change time is the modification time of the file, and
  the notification is stamped with the wall clock. The `write` lines give the difference between
  the two methods. Percentiles are nearest-rank.
- **Columns.** `n`: changed files. `missed`: files with no notification after the change within
  8 s. `early`: notifications that came before the change was complete; in `emacs-next` these are the
  notifications of the first of the two saves. `ev/chg`: notifications per
  changed file, for that file or without a name. `other`: notifications for other names (temporary
  files, backups, `.git`).
- **Idle.** One JVM per mechanism, 200 files, no change; process CPU time over the period after 10 s
  of settling. `none` is a JVM with no mechanism, to subtract. A young JVM still runs interpreted
  code: the default 60 s gives the cost of the first minute, `-t 600` is closer to a long session.
  Threads and descriptors are counted
  from outside with `ps -M` and `lsof`. Work done in the kernel or in `fseventsd` on behalf of the
  process is not included.
- **Scope of the comparison.** Polling and the hint variants compare only the regular files directly
  in the directory; subdirectories are ignored by that code, not by FSEvents, which is recursive.
- **Probe.** One occurrence of each awkward case (Emacs saves, a file kept open, symbolic links,
  the directory removed and recreated, a storm of changes, a blocked consumer) with every event
  printed.
