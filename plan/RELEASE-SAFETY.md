# Safety release record

Each criterion of `SAFETY.md` §12. A row is closed only by a run on the released commit.
The runs are kept short on the owner's order (DEC-039): one hour of fuzzing in all.

The rows are those of the second wave (DEC-040, DEC-041), `542c8e1c`: each row says what was run again on it. The third wave (DEC-038 item 60) and the runs of the workflow `systems.yml`,
the only place where anything has run on Windows or Linux, are below the table.

| Criterion | Evidence | Date | Run by | State |
|---|---|---|---|---|
| Fuzzing: parser, inline, timestamp, codec | Rehearsal, 2 minutes each, seed 20261229: no finding. Release: `./og fuzz --target all --minutes 30 --seed 20261230` at `8f4de3bb`: parser 1,304,865 inputs, inline 8,197,030, timestamp 64,796,608, codec 41,442,271, no finding. The released code differs from that commit in `engine` only; `org-core`, which these targets run, is the same. Second wave: `org-core` is still the same as at `8f4de3bb`, so the run was not repeated. | 2026-12-29 / 2026-12-30 | implementer / lead, unattended | met |
| Fuzzing: every operation | Rehearsal, 2 minutes, 19,706 files: no finding. Release: `./og fuzz --target operations --minutes 30 --seed 20261230`. First run at `8f4de3bb`: 252,393 files and two findings in `InTurn` (seeds 20316989 and 20418217), both fixed (M9-T05). Second run at `d5c46a75`: 249,846 files, no finding. Second wave, third run, `--seed 20261231` at `e735da46` (the released code but for two lines of the bundles and two tests): 256,171 files, no finding. | 2026-12-29 / 2026-12-30 | implementer / lead, unattended | met, after one fix |
| Faults at every step of §3 | `EveryStepTest`: 9 ways of writing, one fault at every call, four lasting troubles, another program at each call; `RecoveryTest`, `ExternalChangeTest`, `AtomicReplaceTest`. 12 faults planted by the implementer and 6 by the lead, all caught. On the release: the same tests in `./og check` at `d5c46a75` (38,657 tests, none failed), with `WriterFaultsTest` for the window. Second wave: the same tests in `./og check` at `542c8e1c` (39,607 tests, none failed), with the store's tests on a simulated file system without POSIX permissions; 26 more faults planted by the lead on the lots of the wave, 25 caught, the other one (a flush opened for writing) now pinned by `aFileThatCannotBeWrittenIsFlushed`. | 2026-12-29 / 2026-12-30 | implementer, lead | met |
| Mutation of the gate and the coordinator (not a criterion of §12; optional, about 50 minutes each) | 216 + 160 mutants, none surviving at M3 | 2026-12-28 | lead, unattended | met at M3; not repeated unless the owner asks |
| Oracle regeneration | `./og oracle` without `--update`: exit 0, no `EXPECTATION DIFFERENCE`, `MISSING` or `OBSOLETE`; cases 2039 (54 syntax, 134 agenda and 6 links dumps), at `d5c46a75`, with the reference Emacs built from source (a warning says it is another build than the one that recorded the cases); `git status --short oracle` empty Second wave, at `e735da46`: 2052 cases (54 syntax, 134 agenda and 7 links dumps), no difference, same warning. | 2026-12-30 | lead, unattended | met |
| `./og corpus` on the real directory | `./og corpus <org dir> --preferences <file.toml> --today YYYY-MM-DD`: round-trip and tiling failures ____ (must be 0); diagnostics as expected: yes / no | ____ | owner | open |
| Dry-run mode | `ApplyCommandTest`, `PartsTest.aDryRunShowsEveryFile`, `WriteCoordinatorTest.dryRunShowsTheChangeAndWritesNothingAnywhere` Second wave: in the lead's check at `542c8e1c`. | 2026-12-29 / 2026-12-30 | implementer (tests); in the lead's check at `d5c46a75` | met |
| Dry runs on a copy of the real directory | `./og apply <copy of org dir> <operation> FILE:LINE …` without `--write`: operations tried ____; unexpected outcomes ____ | ____ | owner | open |

## Third wave and the workflow on Linux and Windows

On macOS, at `83e64faa` (2026-12-30, lead, unattended): `./og check` exit 0 in 36 minutes —
`org-core` 1,199 tests, `store` 923 (8 skipped), `engine` 29,611, `app` 4,518, `cli` 140,
`oracle` 4,409, `checks` 355, none failed; `./og oracle` without `--update`: 2,071 cases, no
difference, on the reference Emacs built from source (warning for another build only); `./og
package link` exit 0. The lead planted 51 faults of its own in the lots of the second and
third waves: 50 failed a test, at once or after a test was added for them, and one changes
nothing (a link in a watched folder is kept out twice). Fuzzing was not run again (DEC-039):
the gate and the parser are as in the rows above, except for the turns of `OrderedFileOps`,
which do nothing with POSIX.

The workflow is started by hand and uses the owner's minutes. Runs of 2026-12-30, with the
commit and what they showed:

| Run | Commit | Systems | Result |
|---|---|---|---|
| 52719531018 | `448e4a51` | both, with the image | Images built and started headless on both. Checks: Linux `store` 3 and `app` 55 failed; Windows stopped at the first command (line ends). |
| 52723493060 | `ce344e80` | Windows | `cli` 93, `engine` 62, `store` 64 failed; `app` cut by its time limit. All were paths, line ends and names in tests, and three defects of the product (the lock name of Emacs, the search of a path, the stat of a link). |
| 52745727032 | `257159d8` | both | Linux: 1 failed in `app`. Windows: all green but `app`, 20 failed of 4,248. |
| 52751876579 | `bc015b86` | both, image only | Windows: `.msi` made, taken apart, checked and started headless. Linux: `.deb` and `.rpm` made, but without their icon. |
| 52753091647 | `f8a047e3` | Linux, image only | `.deb` and `.rpm` made, checked with their icon, started headless; `apt-get --simulate` accepts the `.deb`. |
| 52778948425 | `c681bf7b` | both | **Linux: the whole check green.** Windows: 15 failed of about 39,700 (9 of M10 in `store`; the lock of DEC-042 never removed, 4; a name refusal, 1; `FILE_IN_USE`, 1). |
| 52806645943 | `83e64faa` | Windows | The six of the waves are gone: the lock is removed on a real Windows, no `FILE_IN_USE`. Left: 9 of M10 in `store`, 1 of M10 and 1 of the calendar in `app`. |
| 52815703157 | `9493e65d` | both | Linux: the whole check green, `:store:testIgnoringCase` included. Windows: 7 failed of about 41,800, all in tests that M10 added since the run before (`app` 6, `engine` 1); nothing of the waves fails, `store` 938 without a failure, the change of the letter case of a name included. |
| 52850830008 | `02594db2` | both, with the image | Version 1.1.0 (M10) and the first commits of M11. Installers made, checked and started headless on both. Everything but `app` green on both (`store` 1,388 on Linux and 1,007 on Windows, `engine` 30,169). `app`, 5,049 tests: 16 failed on Linux and 6 on Windows, all in window tests of M10 and M11 added or changed since the run before (widths with the fonts of these systems, a path shown with the separator of Windows); nothing of the waves fails. |
| 52869006166 | `37d2a722` | both | After the corrections of M10 and M11: every window test of the run before passes on both systems. Linux: 1 failed of about 42,800 (`store`, a test that asks whether the threads of a closed executor still live). Windows: 1 failed of about 42,400 (`app`, a calendar test that reads a notice before it is there). Both are tests of the base plan that passed in every run before; with their implementers. |
| 52947716669 | `4f89c810` | both | The first batch of M12 (the layout `journal` by default, palettes) and the two tests corrected after the run before, which pass. `app` 5,394 tests on each system. Linux: 3 failed (`JournalPageTest` ×2, the name of a day cut with the faces of the runner; one wait of M10). Windows: 3 failed (`JournalPageTest`; a limit of time of M10 in `engine`; `StructureActionsTest.onlyHalfIsUndone`, a write refused with `FILE_IN_USE`, the first in five runs: who held the file is being looked for). |
| 52963801761 | `5115d0fa` | both | The whole of M12 and the window tests that read through the turns of the store: no `FILE_IN_USE`, and the names of the days of the journal page are whole. `app` 5,526 tests on each system. Linux: 4 failed (three of the journal layout; `SystemEventsTest`, a list read before the day changed, once in twelve runs). Windows: 3 failed (two of the journal layout, one of them an image compared pixel by pixel; and the calendar one pixel higher after a move to the next day, which stays after a layout: the pane of the day's note has a least height that is not a whole number, being looked at). |
| 52989950222 | `058a0192` | both | The icon buttons as high as their icon, and the second batch of M12. Every failure of the run before is gone on both systems: the calendar does not move by a pixel on Windows, and the image of the journal layout is the same on the three systems. `app` 5,655 tests on each system. Linux: 4 failed, Windows: 3 failed, all in the new page face of the editor (M12: where a joined paragraph wraps, asserted with the figures of one face). Windows, engine: `ComputedDatesSpeedTest` at 109.375 ms for a limit of 100, seven steps of a clock of 15.625 ms (M10's test, taken by the lead). |
| 53007928513 | `9a81afff` | both | **Green on both systems, every module**: the first run of the whole `./gradlew check` without a failure on Linux and on Windows. It holds the base plan, M10, M11 and M12 with its page face, the icon buttons as high as their icon everywhere, and the speed of computed dates measured against a reference. The workflow keeps the results of the tests only when a job fails, so there are no counts for this run; the run before had 5,655 tests of `app` on each system. |

What the runs do not show: an installation, an upgrade or a removal of a package; the window
on a lit screen, its look, input methods, screen readers and the tray; a power cut; FAT and
exFAT volumes; a file held open by Emacs or a scanner, which is refused at once and never
tried again (`SAFETY.md` §1). The move by one pixel of the calendar on Windows came now and
then (runs 52745727032, 52806645943 and 52963801761, where it stayed after a layout). Its
cause, measured on macOS and inferred for Windows: a button that shows an icon only still
counts the line of its hidden text in its least height, and JavaFX does not give that line
the same height each time, so the header of the window was 47 or 48 high. Since the run
52963801761 the icon buttons of the header, of the small month and of the day's note are as
high as their icon, and the note of the day no longer gives way before its buttons in a
short window; three more faults of the lead (54 in all) were planted there: two are caught,
and the third showed a line that was not needed, which was removed. The next run on Windows
says whether that was all; the buttons of the journal layout that are built the same way are
M12's.

Open after the run 52947716669, for whoever works on these parts next. (1) The write refused
with `FILE_IN_USE` in `StructureActionsTest.onlyHalfIsUndone` was most likely the test's own
look at the file every 10 ms; since `03a03e33` the window tests read through the turns of
the store, and the next run on Windows says whether that was all. (2) Code of M10 looks at
files outside the turns, off the coordinator's thread: `LinkedFiles.at`, `AttachedFile.look`
and `LinkActions.missingNote` (a link followed in the instant of a write of its target), and
`NoteImages`/`ImageFile`, which read a whole image, so that on Windows a folder renamed or
put in the trash while one of its images loads can be refused because of orgami itself; a
`.ics` inside the workspace has the same effect. The refusal is clean and nothing is lost.
The way through is `store.FileLook`, with a method that reads. `EmacsPolicy` was read again:
every look of it is on the coordinator's thread, previews included. (3) Two tests of M10
failed once each: `FilesUnderWayTest.aFileThatIsInTwoPlacesIsToldNowAndAtTheNextStart` on
Linux (a wait of a minute) and `ComputedDatesSpeedTest [4]` on Windows (a limit of time on a
shared runner). Since the run 52989950222 that test compares each query with the same query
over entries that have no computed date, measured in the same run for at least 150 ms of the
processor, and keeps its limit of 100 ms only where the clock moves by a millisecond or
less: on Windows the clock moves by 15.625 ms. Two savings were seen and not made, the cost
being 36 ms for 10,000 entries here: keep the nearest day of an entry for the length of one
evaluation, and give `DiaryRule.next` a last possible year for a `diary-block` that is
wholly past.

## Version 1.1.0 (M10)

Run by the lead, unattended, on 2026-12-30, in proportion (DEC-039). The batch was checked
alone at `bd550c04`, then moved onto M11 (`5f7dabd3`), which had reached `master`
meanwhile, and checked whole again at `96e34b17`.

| Check | Commit | Result |
|---|---|---|
| `./og check` | `96e34b17` | BUILD SUCCESSFUL in 27m 52s, no failure. Before the move, at `bd550c04`: BUILD SUCCESSFUL in 30m 41s, no failure. A run before the last fixes had one failure of 4,782 in `app` (`ChangesTest.aFieldCommittedWhileTheEntryIsReadIsAppliedToWhatIsRead`, a test older than M10); it passed alone and in both runs since. |
| `./og oracle` | `bd550c04` | 2093 cases, 54 syntax, 163 agenda, 10 links, 20 tasks, 2 attachments and 10 groups dumps: no difference (the warning of another build only). Not repeated after the move: M11 changed nothing that the oracle reads but five keys of the preferences. |
| `./og fuzz --target all --minutes 10` | `bd550c04` | seed 1798663354180: parser 332,750 inputs, inline 1,936,581, timestamp 15,660,514, diary 10,587,062, codec 9,970,356; no finding. |
| `./og fuzz --target operations --minutes 10` | `336d8d9d`, the branch of the fix, before the last commits of the store | seed 1798662412838: 65,736 files, no finding. Before the fix: a finding in the rename of links (M10-T12), seeds 1798657330004, 1798659168858 and 1798661061532, which now replay clean. |
| Mutation | `ba677ba4`, on its branch | the 5 repaired and 21 new entries of `coordinator-mutants.txt` only: all killed. No full pass. |
| The workflow of the other systems | | started by the session that leads Linux and Windows, after this record; its runs are in the table above. |

Not shown by these: anything on a lit screen; Show in the File Manager and the opening of an
attached file by the system, which no agent runs; a move between two real disks; the creation
time on NTFS.

## Notes

What the owner's two commands print: counts, Org words, names declared in the preferences,
places of problems, hashes and sizes, and the relative names of files (the five largest and
any with a problem). A file name can be personal: read the output before pasting it
anywhere, or report the figures only. `--diff` prints text of the files and is not for a
report.

Known limits: the window between the recheck and the rename (§3); no real power cut tested;
cloud-synchronised folders not tested (M3-T06); after a stop between two files of one
command, the next start says which files were written and which not, but does not finish
or undo the command, and says nothing if the record of the command could not be written;
nothing of the store has run on Windows or Linux outside the workflow `systems.yml` (see above); a foreign empty file put
under the name of a file being created is taken for ours.
