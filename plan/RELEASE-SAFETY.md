# Safety release record

Each criterion of `SAFETY.md` §12. A row is closed only by a run on the released commit.
The runs are kept short on the owner's order (DEC-039): one hour of fuzzing in all.

| Criterion | Evidence | Date | Run by | State |
|---|---|---|---|---|
| Fuzzing: parser, inline, timestamp, codec | Rehearsal, 2 minutes each, seed 20261229: no finding. Release: `./og fuzz --target all --minutes 30 --seed S`, seed ____, inputs ____ | 2026-12-29 / ____ | implementer / lead, unattended | open |
| Fuzzing: every operation | Rehearsal, 2 minutes, 19,706 files: no finding. Release: `./og fuzz --target operations --minutes 30 --seed S`, seed ____, files ____ | 2026-12-29 / ____ | implementer / lead, unattended | open |
| Faults at every step of §3 | `EveryStepTest`: 9 ways of writing, one fault at every call, four lasting troubles, another program at each call; `RecoveryTest`, `ExternalChangeTest`, `AtomicReplaceTest`. 12 faults planted by the implementer and 6 by the lead, all caught. On the release: ____ | 2026-12-29 / ____ | implementer, lead | met on `fe70c8d7`; to repeat |
| Mutation of the gate and the coordinator (not a criterion of §12; optional, about 50 minutes each) | 216 + 160 mutants, none surviving at M3 | 2026-12-28 | lead, unattended | met at M3; not repeated unless the owner asks |
| Oracle regeneration | `./og oracle` without `--update`: exit 0, no `EXPECTATION DIFFERENCE`, `MISSING` or `OBSOLETE`; cases ____; `git status --short oracle` empty | ____ | lead, unattended | open |
| `./og corpus` on the real directory | `./og corpus <org dir> --preferences <file.toml> --today YYYY-MM-DD`: round-trip and tiling failures ____ (must be 0); diagnostics as expected: yes / no | ____ | owner | open |
| Dry-run mode | `ApplyCommandTest`, `PartsTest.aDryRunShowsEveryFile`, `WriteCoordinatorTest.dryRunShowsTheChangeAndWritesNothingAnywhere` | 2026-12-29 | implementer (tests) | met; to repeat |
| Dry runs on a copy of the real directory | `./og apply <copy of org dir> <operation> FILE:LINE …` without `--write`: operations tried ____; unexpected outcomes ____ | ____ | owner | open |

What the owner's two commands print: counts, Org words, names declared in the preferences,
places of problems, hashes and sizes, and the relative names of files (the five largest and
any with a problem). A file name can be personal: read the output before pasting it
anywhere, or report the figures only. `--diff` prints text of the files and is not for a
report.

Known limits: the window between the recheck and the rename (§3); no real power cut tested;
cloud-synchronised folders not tested (M3-T06); after a stop between two files of one
command, the next start does not say that the command was partial; a foreign empty file put
under the name of a file being created is taken for ours.
