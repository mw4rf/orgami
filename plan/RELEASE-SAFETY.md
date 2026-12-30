# Safety release record

Each criterion of `SAFETY.md` §12. A row is closed only by a run on the released commit.
The runs are kept short on the owner's order (DEC-039): one hour of fuzzing in all.

The released code is now that of the second wave (DEC-040, DEC-041), `542c8e1c`: each row says what was run again on it. Nothing of it has run on Windows or Linux
except in the workflow `systems.yml`, whose result is below the table.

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

What the owner's two commands print: counts, Org words, names declared in the preferences,
places of problems, hashes and sizes, and the relative names of files (the five largest and
any with a problem). A file name can be personal: read the output before pasting it
anywhere, or report the figures only. `--diff` prints text of the files and is not for a
report.

Known limits: the window between the recheck and the rename (§3); no real power cut tested;
cloud-synchronised folders not tested (M3-T06); after a stop between two files of one
command, the next start says which files were written and which not, but does not finish
or undo the command, and says nothing if the record of the command could not be written;
nothing of the store has run on Windows or Linux outside the workflow `systems.yml`; a foreign empty file put
under the name of a file being created is taken for ours.
