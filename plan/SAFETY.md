# SAFETY — Data-integrity contract

This document is normative and outranks every other document of the plan (DEC-007).

Goal: the application cannot corrupt an Org file. "Corrupt" means any of the following:

- a byte changes outside the region an operation was meant to change;
- a file is left truncated, partially written or empty;
- a change made by Emacs, Git or a sync client is overwritten or lost;
- text that the application does not understand is altered, reordered or dropped;
- an operation applies to another entry than the one the user acted on.

The design does not rely on the code being bug-free. It relies on independent checks placed
between every computation and the disk, so that a bug results in a refused write, never in a
bad write.

## 1. Invariants

Each invariant has an identifier used by tests and code comments.

| Id | Invariant |
|---|---|
| S1 | **Lossless reading.** For every file accepted for writing, `encode(decode(bytes)) == bytes`, and the text of the parsed document equals the decoded text. |
| S2 | **Total parser.** Parsing any string terminates without exception and yields a tree whose leaves tile the text exactly. |
| S3 | **Splice-only writes.** New content is `old text + ordered, non-overlapping replacements`. No component produces a whole file from a model. |
| S4 | **Containment.** Every replacement lies inside the region declared by the operation (an entry, a headline line, a drawer, a section). Text outside the declared regions is byte-identical before and after. |
| S5 | **Expected effect.** After the splice, the new text parses, and its structure differs from the old one exactly as the operation specifies and in no other way. |
| S6 | **Fresh base.** A splice is computed on the bytes read from disk inside the same transaction. No write is computed from an older copy. |
| S7 | **No lost update.** The file is replaced only if its fingerprint on disk still equals the fingerprint of the bytes the splice was computed on. |
| S8 | **Atomic replace.** Readers see the complete old file or the complete new file, at any instant and after any crash. |
| S9 | **Read-back.** After replacement, the file is read again and its hash must equal the hash of the intended content. |
| S10 | **Recoverability.** The content of a file before each write is retained in the backup vault for the retention period, and every write is journalled with its inverse. |
| S11 | **Single writer.** All writes of a workspace go through one coordinator, one transaction at a time per file. |
| S12 | **Read-only fallback.** A file that fails a precondition is opened read-only with a visible reason. Nothing is ever "repaired" silently. |

**Without POSIX permissions (Windows; DEC-041).** S1 to S8 and S10 to S12 hold as designed;
a file has its old or its new content, whole. Three promises are weaker, named by
`Guarantee` and listed in the diagnostics. (a) S9: the content is flushed before the
rename, but a directory cannot be flushed; after a power cut a confirmed write may be gone
and the old content back, although the journal says committed. If the two files of a move
are in different folders, the removal may survive without the addition; the text is then in
the backup of the source. (b) A replaced file keeps its own access list and owner: the new
file has them before its first byte, and a write that cannot give them is refused. The
journal, the backups and the locks are for their owner only. Only a volume without
permissions and access lists (FAT, exFAT) has neither promise; the diagnostic report says
so for the folders of the workspace. (c) A file has no identity: S7 rests on real path,
size, time and SHA-256. A file held open by another program is refused, without retry;
orgami is never that program: where an open file cannot be replaced, its own looks at a
file and the replacement of that file take turns (`OrderedFileOps`), and the turn is taken
before the check of S7, so the write waits for nothing between its check and its rename. A
POSIX system where one of these calls fails refuses or reports as before. On a real
Windows volume (NTFS) all of this has run only in the workflow `systems.yml`, whose runs are
in `RELEASE-SAFETY.md`; never on FAT or exFAT, and never under a power cut.

## 2. Text model

- Files are read as bytes and decoded as UTF-8 with a strict decoder. A byte order mark is
  kept as an ordinary leading character. Line endings are never normalised: `\n`, `\r\n` and
  mixed endings are preserved as found; a missing final newline stays missing. In a file
  with mixed line endings the carriage return is a character of its line, as in Emacs.
  Reading never adds a final newline; a write adds the missing one, as Emacs does when it
  saves, as a declared edit of the plan (`FIDELITY.md`, common rules).
- A file that is not valid UTF-8 is read-only (S12). The reason is shown; the file is still
  displayed using a lenient decoding that is never written back.
- The decoded text is immutable. Positions are offsets into it. The tree holds spans, never
  copies that could diverge (DEC-006).
- S1 is checked on every load, not assumed.

## 3. Transactions

Every modification is a transaction executed by the write coordinator (S11):

```
 1. LOCK       acquire the per-file slot of the coordinator
 2. READ       read bytes from disk; compute fingerprint F0 (size, mtime, SHA-256)
 3. DECODE     strict UTF-8; verify S1; otherwise abort -> read-only
 4. PARSE      build the tree; verify tiling (S2)
 5. LOCATE     find the target entry (see §5); otherwise abort
 6. PLAN       the operation returns an EditPlan: replacements + declared regions
                + expected structural delta
 7. APPLY      compute the new text in memory
 8. GATE       run every check of §4 on (old text, new text, plan)
 9. BACKUP     store the old bytes in the vault; append "begin" to the journal
10. WRITE      temp file in the same directory, full content, flush to stable storage
11. RECHECK    fingerprint on disk must still be F0 (S7); otherwise delete temp, abort
12. REPLACE    atomic rename of the temp file over the target (S8); flush the directory
13. READBACK   read the file; hash must equal the hash of the new content (S9)
14. COMMIT     append "commit" to the journal; publish the new snapshot
15. UNLOCK
```

Abort at any step before 12 leaves the file untouched. The UI reports the reason and offers to
retry on the fresh content; it never retries by itself with a stale plan. A failure after
the replace (directory flush, read-back) is reported as "replaced, not confirmed", never as
a refusal; the file is read again before anything else is done with it (M3-T05, M3-T07).

Between steps 11 and 12 an external writer can still replace the file. This window is a few
system calls long and cannot be closed without cooperation from the other writer. A change
made in it is overwritten and the write ends as replaced: the backup of step 9 holds the
content we read, not that change, and the read-back (13) only sees what happens after the
rename. A change in place that keeps size and modification time is missed from the recheck's
reading on. A program that began to rewrite the file in place before step 2 and ends after
step 12 writes into a file without a name, and its last part is lost. Measured at M3-T11 on
a loaded machine: about 0.25 ms from the last stat to the rename, 3 to 8 ms at the 99th
percentile. Emacs lock files are reported (§7). The recheck of step 11 compares the resolved
path, everything `stat` gives and the SHA-256; a touched file counts as changed. It is done
once, directly before the rename, and looks at the path and at `stat` both before and after
reading the content. The
residual risk is part of the user documentation.

Operations spanning two files (refile, archive) are ordered so that a failure duplicates text
and never loses it: the destination is written and committed first, the source second. The
journal records the pair; recovery reports a half-done pair and completes nothing by itself
(§8: no file is modified during recovery without the user's decision).

As built (M5-T15): in the window one command is one undo step, however many files it writes.
Each file is written once, or once per pair for a move to another file. Several entries of a
file are found before the first change and followed through each plan to their turn,
whatever the order; one that is taken away or rewritten before its turn, or that contains
another one, refuses the whole. If there are several
parts, every write is tried first without writing, and one refusal stops all of them. If a
write is refused later, what was written stays, is said file by file, and Undo takes it
back. Undo goes from the last write to the first, and for a pair takes back the removal
before the addition, so the text is never in no file. A pair whose second write is not
certain is one step: neither half is undone alone unless it is certain that the other was
not made (M9-T05). If the step created a file, its undo
is refused as a whole. A synchronisation waits for the last write. A deletion is refused if
the entry, or anything under it, is not what the user was shown.

As built (M7-T10): a change of fields of several entries is not all or nothing. It is tried
first without writing, and what is refused is told before the first write. If a write is
refused later, its file is tried again entry by entry, what stands in the way is left out,
and the rest is written through the same gate. After a write that is not certain nothing
more is written. Undo takes back all that was written. Commands that change the structure
still refuse as a whole, also when an earlier step makes the entry of a later one
impossible to tell from another, and when one of their steps, other than the last, changes the
settings of the file (a `#+TODO:` line that leaves with an entry): the later steps would be
planned with settings that no longer hold.

A transaction left without completion is examined by the recovery before its file is read
again for a write; if no conclusion is possible, the write is refused (M3-T09: the journal
refuses to begin over an unsettled transaction of the same file).

## 4. The gate

The gate is a separate component from the operations. It receives the old text, the new text
and the plan, and trusts none of them. All checks must pass.

| Check | Content |
|---|---|
| G1 Containment | Recompute the diff between old and new text independently of the plan. Every changed range must lie inside a declared region (S4). |
| G2 Reparse | The new text parses and tiles (S2). |
| G3 Outside identity | For every entry not declared as affected, the entry's text hash is identical before and after, and the sequence of those entries is unchanged. |
| G4 Structural delta | The list of headlines (level, keyword, priority, title, tags), planning lines, drawers and properties of the affected entries differs exactly as the plan's expected delta says (S5). |
| G5 Encoding | The new text encodes to UTF-8 and decodes back to itself; no lone surrogate, no change of line-ending style inside touched lines, no newline introduced into a single-line field. |
| G6 Size sanity | The size change equals the sum of the replacement deltas. |
| G7 Target identity | The entry modified in the new text is the entry that was located (same ID, or same path and fingerprint when it has no ID). |
| G8 Syntax safety | No inserted text creates structure by accident: a body line beginning with `*` and a space, an unbalanced drawer or block delimiter, a title containing a newline. Such input is escaped as Org prescribes or the operation is refused. |

A gate failure is a bug in an operation. It is logged with operation name, check identifier
and offsets (no content), surfaced to the user as "change refused, file untouched", and
counted by telemetry-free local diagnostics.

As implemented (M3-T04; where the table left a choice, the stricter reading was taken):

- G1 uses no difference algorithm: the text between the declared regions must reappear
  whole and in order in the new text, found without using the edits. A classic diff can
  place an insertion beside its region when the neighbouring text looks alike.
- G2: the gate parses both texts itself; the old digest must equal the snapshot's.
- G3 compares the texts, not their hashes.
- G4: entries that are kept must also be read the same way, and a declared change must
  actually happen.
- G5: a result without a final newline is refused unless the plan declares its removal
  (undo). An edit may neither split nor create a `\r\n`.
- G6: the new text equals the old one with the edits applied, and the result stays under
  the size limit.
- G7: path and hash are compared in the old text. Besides the target, only its ancestors
  may be modified (statistics cookies); its descendants only when the operation is on the
  subtree. Additions are in or next to the target, unless it moves.
- G8: blocks, keyword lines and unbalanced delimiters are part of the declared outline
  (`EntryOutline`), so an unbalanced delimiter passes only when the plan declares it. A
  body edit (F19) must therefore refuse or ask before declaring one that the user typed.

Known limits: a file that ends in a lone carriage return cannot receive its final newline,
so writes to it are refused; a new drawer inserted below an unclosed one of the same name
would not be seen (operations insert above, as `FIDELITY.md` says); undo is refused in a
mixed-ending file whose deletion left a single line-ending style.

The gate is the public interface of `store` (`Gate`, `GateInput`, `GateTarget`,
`GateVerdict`): the engine's operations are checked against it in their own tests.

## 5. Locating the target

An operation designates its target with an **entry reference** captured when the user acted:

1. the `:ID:` of the entry when it has one;
2. otherwise the outline path (titles from the root), the ordinal among identical siblings,
   and a hash of the entry's own text at capture time.

At step 5 the reference is resolved against the fresh tree. Resolution fails, and the
transaction aborts, when: the ID is absent or duplicated in the file; the path does not
resolve to exactly one entry; the content hash differs for a reference without ID. Positions
are never reused across transactions.

Duplicate IDs inside a workspace are reported by diagnostics; operations on such entries use
form 2. So does a change that gives, replaces or removes the ID of an entry, or inserts a
heading below one of its lines (the heading can take the drawer with it): designated by its
ID, the gate would refuse it (`IDENTIFIER_CHANGED`).

A reference covers the entry's own text, not the entries it contains. An operation that
removes a subtree after it was copied elsewhere (refile across files, archive) therefore
holds the very text that the first half added and refuses when the subtree it finds differs:
otherwise a child edited between the user's action and the write would be deleted without
having been copied (M4-T12, rule of the test package's `README.md`).

## 6. Files on disk

- The temp file is created in the target's directory, with the target's permissions, under a
  name that neither Emacs nor Org treats as an Org file: `.orgami-<32 hex digits>.tmp`
  (M3-T05; checked once with Emacs in batch mode, not yet an oracle case). Leftover temp
  files are removed at startup after journal recovery.
- Symbolic links are resolved; the real file is replaced, the link is kept.
- A write-protected file is refused, although a rename could replace it. The new file is
  another file under the same name: hard links, group, access control lists and extended
  attributes are not carried over (M3-T06 looks at what that costs). Its creation time
  is, as a best effort (M10-T07, lead's decision: the sidebar can be ordered by it): it
  is set on the temp file after the flush of step 10 and before the recheck of step 11,
  also when a move to another volume copies. A failure there changes nothing and is not
  reported, and no check, journal record or backup depends on that time. On Linux the
  JDK does not set it. A new file and an export have the time the system gives them.
- Flushing uses the strongest durability primitive the platform offers. On macOS
  `FileChannel.force` issues `F_FULLFSYNC` for files and for directories (M3-T05, read in
  the native code of JDK 25.0.5.1 and consistent with timings: about 4 ms a flush against
  0.03 ms for `fsync`), so no native binding is needed. `FileDescriptor.sync()` is plain
  `fsync` and is never used. Where the volume does not support the request, the JDK fails on
  a local volume and silently falls back to `fsync` on a network volume: durability there is
  a residual risk. Not established: that the rename survives a real power cut (no such
  test), and that the JDK of the final package behaves the same (M9 checks it).
- **Verify** (M3-T06) atomic rename and attribute preservation inside cloud-synchronised
  folders (File Provider locations such as a Dropbox folder under `~/Library/CloudStorage`)
  and inside a Git working tree during a pull.
- The application never creates, edits or deletes: Emacs backup files (`name~`), auto-save
  files (`#name#`), lock files (`.#name`), `.orgids`, archive files unless the archive operation
  is invoked, and any file outside the configured directories.
  One exception (DEC-042): on Windows, the `.git/index.lock` that a `git add` or `git commit`
  killed by orgami itself has left, if it was not there before that command.
  The removal lives in `orgami.store.GitIndexLock`, the only class that deletes a file of
  `.git`; `orgami.engine.sync.GitProcess` calls it after ending its own `git add` or `git
  commit` where programs can only be ended by force, only if the lock is still the file seen
  right after the end and no process of that git lives, never in a dry run;
  `SyncResult.lock` carries the outcome to the synchronisation log. orgami waits for the
  real end of its git inside the time that the stop already had, and a removal that the
  system refuses is tried again inside that time, each time only on the lock seen first; a
  lock that is left is said with its cause (a process alive, unreadable, refused).
- **Names of new files** (W2). A file that orgami makes has a name that Windows, macOS and
  Linux all take, whatever the system at hand (`PortableName`): none of `< > : " / \ | ? *`,
  no control character, no dot or blank at the end, at most 255 bytes of UTF-8, and no name
  that Windows reserves for a device, with or without an extension, in any letter case. A name
  made from a title gets `_` after a reserved word (`con_.org`). A name that the user wrote is
  never changed: a `file_name` pattern, or the path of a file in the preferences, that not
  every system takes gets a warning that names the character or the word, and the preferences
  apply; files that are there under such a name are used as before, and a new one is refused.
  An archive keeps the name that Emacs gives: it is told before the archive is made, and
  refused only on Windows. Files that exist are read and written under any name; nothing is
  renamed by this rule. On Windows a new file whose whole path has more than 259 characters is
  refused.
- **Paths in orgami's own files** (the journal, the record of a command, the key of a
  backup, `state.toml`) are written as the system at hand writes them and are not translated
  between systems: the data directory belongs to one machine. Paths that Org or git read
  (links, archive locations, what Sync commits) are written with `/` on every system.
- An Org file is renamed, moved or put in the trash only by the file operations of the
  store (DEC-043, M10-T11): through the coordinator and the journal, under the conditions of
  a write, with the bytes unchanged. The trash is in orgami's data directory; orgami never
  empties it and never deletes an Org file otherwise. Between two volumes the original is
  removed only after the copy was read back and its hash compared. A place in the trash
  is an end of an operation only for what goes back, as its record says; every other
  path must be absolute, normalised and, by its real path, in the workspace.
  As built (M10-T11): where the file system has hard links, a file takes its new name by a
  link, which fails if anything has that name, and the old name is removed after a last
  look; nothing is ever replaced. Elsewhere (folders, a change of letter case only, volumes
  without links, Windows) the name is looked at and the file renamed: a file that another
  program makes between the two is replaced, without a backup. On the link path, a version
  that another program puts under the old name between the last look and its removal is
  lost; what orgami had read is under the new name and in the backup. After a stop between
  the link and the removal, the recovery removes the old name only if both names are one
  file, and after flushing the new one.

## 7. Coexistence with other writers (DEC-005)

- **Fingerprint before write** (S7) is the correctness mechanism. Watching the file system
  only speeds up refresh (DEC-024).
- A name that starts with `.#` is never a file of the workspace and is never committed by
  Sync, on any system: on Windows the lock of Emacs is a regular file, not a link.
- **Emacs lock files.** When `.#name` exists next to a file, Emacs holds unsaved changes to
  it. Preference `emacs.lock_files` (DEC-030): `warn` (default) writes and shows a warning
  naming the file, Emacs then reports the conflict at its next save; `refuse` refuses the
  write with a per-write override; `ignore` does nothing. In every mode the fingerprint
  check and the backup apply. A lock whose process is gone on this machine counts for
  nothing, as in Emacs; one of another machine or of unknown form counts as held (the boot
  time is not compared: after a crash and a restart a reused process number makes a dead
  lock look alive). An auto-save file `#name#` more recent than the file is a separate
  warning, under `refuse` too: once the file is written, Emacs no longer offers to recover
  it. orgami never creates, changes or deletes a lock. The result carries every reason found
  (lock, auto-save file); the log holds only their keys, never the name of who holds the
  file. Findings: `oracle/README.md`, "Beside an edited file" (M3-T11).
- **External change while the editor holds text.** The note editor remembers the hash of the
  section it loaded. On save, if the section on disk is unchanged, the splice applies even
  when other parts of the file changed. If the section itself changed, the user chooses:
  keep theirs as a copy below, discard, or compare. As built (M8-T03): nothing is written
  until the user has chosen. Keep both gives the text of the file, a blank line, the typed
  text, the child entries of the file, then the typed child entries that are not there
  already; it goes into the editor as one step and through the ordinary save; it is refused
  if an `ID` would be there twice, and is not offered for a whole file or the text before
  the first headline (the `#+` lines would be there twice). An entry that is gone or
  uncertain is never written: its text goes to the clipboard or is given up. A change
  around the text that is only found at save time gets one more try on the new state. Saves
  made by themselves never happen under a dry run.
- **Reload.** When a fingerprint changes, the file is reparsed and views update. Selection
  and scroll position are restored through entry references.
- Recommended Emacs setting, stated in the user documentation: `global-auto-revert-mode`.
- **Synchronisation.** While a synchronisation runs, `Writer` refuses every write, the
  calendar export included. Git starts once the last write has ended; writes are let through
  again after the files have been read again (M7-T06).
- **Versions (DEC-050, M15).** git is another writer in one case only: a merge, under the
  hold above. A commit made by orgami (`add`, `commit`) changes no working file and holds
  no write: git reads each file as one whole, old or new (§6). A merge is rehearsed first
  without touching a file; when it is not clean nothing is touched, and the resolved
  files become a merge commit by git's own plumbing on an index of orgami's, to which the
  branch moves by a fast-forward: a working file never holds a conflict mark, and a stop
  at any step leaves the folder as it was. The resolved text of an Org file is made of
  slices of the three versions and passes the gate's checks of content before it becomes
  an object. Reading a history takes no lock and changes neither a file nor the index.
- **The files of a merge (M15-T11).** In the directory of git orgami has two files of its
  own, `orgami-merge-index` and `orgami-merge-target`, written by git alone and deleted
  by `store.GitMergeIndex` alone, with their locks: no other file of that directory is
  deleted (the lock of the index on Windows apart, §10). The second is there from before
  a merge moves the files until they are all in place: found at a later time, it tells
  that a merge was cut short, and no file that the merge left in part is committed.
- **The questions of ssh (M15-T03).** A run of git that may ask gets a socket of its own
  in `<data>/ask/` (a folder for the user alone, the socket too) and a random word of 256
  bits in its environment; `store.QuestionFiles` is the only writer there and never
  writes an Org file. A question without the word is refused and counted. The words of
  the question and the answer are in no log and no file; the answer is given once and
  cleared. A user who has an `SSH_ASKPASS` or a `GIT_ASKPASS` keeps it: orgami offers
  nothing. Known: JavaFX may keep copies of what is typed in a field; the time taken to
  answer counts in the limit of the run of git, which then ends as a run without answer.
- **A repository made here (M15-T23).** Only where no repository is found, looked for
  again just before `git init`; then one commit of the files of the workspace, named one
  by one (never all that is there). orgami sets no configuration and no remote. Checking
  the connection runs reading commands only and changes neither a file nor the index.
  orgami gives git only the commands of a closed list (`M15.md`, `GitCommandsTest`): none
  throws work away or rewrites history. The text of a version is file text: in memory
  only, never logged, never in a file of orgami's.

## 8. Backups, journal, undo, recovery

- **Backup vault**: before each write, the old bytes are stored under the application
  directory, keyed by file path hash and time. Retention is by age and count
  (`CONFIG.md` §11): a backup is removed only when it is older than `backup_keep_days` and
  `backup_keep_count` newer ones of the same file exist; the newest is never removed. The
  vault is never inside the Org directory. A journal entry cannot begin without its backup
  ("no backup, no write" is in the types).
- **Journal**: append-only records `begin` / `commit` / `abort` with transaction id, time,
  operation name, file path, fingerprints before and after, and the inverse replacements.
  The journal contains file text; it stays local and is never logged or transmitted.
- **Undo** is a new transaction applying the inverse replacements. It passes the same gate,
  and additionally requires the whole file to still equal the "after" content (M3-T07;
  stricter than the region alone, which M4-T12 may relax to). The undo of a creation is
  refused: the application deletes no Org file. An undo that would bring back mixed line
  endings into a file that has become homogeneous is refused by G5. Redo is the undo of the
  undo. A step of several writes that first creates a note (Carry Over to a day that
  has no note; a property given to a day that has none) leaves the creation out of what
  Undo takes back: the note stays, as its template made it (M14-T05, M14-T06). So does a
  folder that was created for it, with what is in it: a folder is no write of an Org file and
  no step of Undo, and orgami does not delete it. It is created and flushed before the first
  write (§10, `WorkspaceFolder`), and only once the user has agreed. If the write is then
  refused or the application stops in between, an empty folder stays, of which the journal
  says nothing as nothing is half-done: the next attempt finds it and flushes it again
  (M14-T15).
- **Recovery at startup**: for each `begin` without `commit`, compare the file with the
  recorded fingerprints. Equal to "before": the write did not happen; record `abort`. Equal to
  the intended "after": record `commit`. Anything else: an external change intervened; report
  it and offer the backup. Never modify a file during recovery without the user's decision.
  The file's directory is flushed before a conclusion is recorded. If a later transaction
  of the same file is on record, the content it started from is compared instead of the
  present one. A file that cannot be read or flushed gives no conclusion. An external change
  stays open and is reported at each startup until the user's decision is recorded.
- **Session** (M3-T07): an instance lock (`instance-<10 digits>.lock`: process and start
  time; one machine only) is taken before the recovery; without it nothing is written.
  Backups and journal segments are pruned at start, and once a day after a write, in parts
  and only when no write waits: a write that arrives meanwhile waits for one part at most
  (the backups of one file, or the journal). What cannot be removed then is reported by the
  next start. Segments go
  oldest first, when older than `backup_keep_days` or beyond 64 MiB in total, never from the
  first one that holds a transaction without completion or a half-done pair; the size cap
  can therefore remove recent undo history.
- The journal also records `unconfirmed` (replaced, not confirmed) and `pair settled` (the
  user has dealt with a half-done pair).
- **The coordinator** runs one transaction at a time for the whole workspace, in the order
  of submission, always from the file as read from disk (S6), never from a displayed
  snapshot. There is no automatic retry after a change on disk (§10). A new file is created
  empty and exclusively, then replaced like any other; a crash may leave it empty, which
  recovery records as "not written". The second member of a pair runs only if the first is
  committed; between the two the text exists twice, never zero times, and the half-done pair
  is reported at each start until the user settles it. The policy on other writers (§7) is
  asked after the gate and before the backup. A dry run writes nothing at all.
- A "Restore from backup" command lists vault entries with a diff against the current file.
- **Restoring a backup** is a write like any other (operation `restore-backup`): it passes
  the gate and the policy, makes its own backup and journal record, and can be undone. It is
  made against the file as it was compared: if the file has changed since, it is refused
  (`restore.changed-since`) and compared again. The backup is looked for among those of that
  very file, by place and content. It is refused during a synchronisation and rehearsed
  under a dry run. A missing file is not created again. A content that the gate refuses is
  shown with the place of the backup. Listing and comparing write nothing.
  The name of a backup has the fingerprint of its content; a backup that no longer holds
  it is refused, never restored.
- **The three gestures of the past (M15-T15).** While a version of the past is shown the
  note is read only, and every command that may write is refused (`CommandId.mayWrite`,
  a list without a default: a new command has to say it). Three commands are the
  exception and exist for that alone (`CommandId.isFromThePast`): Restore This Version…
  and Restore This Entry go through the gate as below; Take Back This Passage is typed
  text, put into today's text as one step of the editor and saved as the editor saves,
  and only where the lines around its place are unchanged. Mark This Version (M15-T20)
  writes no Org file: it commits. The choice between two machines (M15-T22) writes
  nothing itself: `Session.resolveConflict` alone merges, after the two sides were
  compared again and found to be those that the sheet showed.
- **Restoring from a version of git** (DEC-050, M15-T07) follows the same rules as
  restoring a backup: `restore-version` (the whole file), `restore-entry` (one entry: a
  splice) and `restore-file` (a deleted note, made again as a new file is made) pass the
  gate and the policy and make their record; each is made against the file as it was
  compared, refused during a synchronisation and rehearsed under a dry run. orgami never
  asks git to change a working file for a restore. `restore-version` and `restore-entry`
  make their backup and can be undone. `restore-file` is a creation: like any new note it
  has no backup to make and no undo (the note is put in the trash to take it back); its
  folder must still be there, and its name must be free, also of a name that differs only
  by its letter case or by how an accent is written. A file holds the version byte for
  byte or is not written: no final newline is added, so a deleted note whose last line
  has no end, or that is empty, is refused with its reason. Archive files stay read-only
  for these three (DEC-029). In the journal a remade note is named
  `restore-deleted-file`, since `restore-file` there is what takes a file out of the
  trash. `restore-entry` sees one file: the caller checks that an `ID` that comes back is
  nowhere else in the workspace.
- The write that a backup was made for is named from the journal, by file, content and
  time; the time is needed, as two writes may start from the same content. A backup without
  a record is listed without a name.
- Refused restorations are among the incidents of the diagnostics, in codes. A dry run that
  shows a change is not one: nothing was refused.

**Commands of several writes** (W2): before its first write, such a command (an undo or a
redo too) is on record in `commands/commands.toml` of the application directory: operation,
and the files it is to write; never content. The record is removed when the command ends.
One that a start finds is judged after the recovery, from the journal: the identifiers of
the transactions of a command are made from its own. Each file is written, written in part,
not written, or not known (no conclusion, or the end of the journal cannot be read). It is
told once, and nothing is finished or undone by itself; if all was written, nothing is told.
An unreadable record is told and removed. The record is only for telling: if it cannot be
written, the command is made all the same. A dry run records nothing.

## 9. Read-only conditions (S12)

A file is read-only, with the reason displayed, when: it is not valid UTF-8; S1 fails; it is
larger than the configured limit; it lives outside the configured directories; it is an
archive file (written only by the archive operation, DEC-029); the file system refuses writes
to it or to its directory; its fingerprint cannot be computed; its only line ends are lone
carriage returns (V-08); its syntax settings cannot be computed. Every reason that applies
is kept, not only the first. Writable content exists as a type (`OrgText`) that only strict
decoding followed by the S1 check can build (M3-T02). A workspace is read-only when the journal or the vault cannot be written:
no backup, no write.

## 10. What the code must never do

- Write an Org file with any API outside `store` (enforced by an architecture test that scans
  for file-writing calls in other modules).
- Serialise a tree, a model object or a view state into file content.
- Trim, re-indent, re-wrap, re-align or re-encode text that an operation does not target.
- Reorder properties, tags, drawers or entries as a side effect.
- Add an `:ID:` to an entry the user did not act on, unless the preference `ids.ensure`
  says so. With `ids.ensure = "file"` (DEC-028) the completion of missing IDs is its own
  transaction after the user's operation: its declared regions are exactly the headings
  lacking an ID, its expected delta is "one `:ID:` property added per such heading", and
  it has its own journal record. It never rides inside another operation's plan.
- Keep a file open across transactions, or keep offsets across transactions.
- Retry a refused write automatically.
- Log or copy into the diagnostics any text of a file, title, tag, keyword, property, name
  given in the preferences, path, or message of an exception. `orgami.store.Log` takes only
  literals and `LogValue`s; `LogGuard` lists the reviewed uses of `LogValue.key` (M9-T09).

Besides Org files, orgami writes only its own files: those of its data directory
(`ApplicationFile`), and files it makes for other programs at a place the user chose, such
as the iCalendar export (`ExportFile`, M7-T07). An `ExportFile` starts with a mark. It is
created where nothing has its name, or replaced as a whole, by the steps of S8 and S9, if
the existing regular file starts with that mark and did not change meanwhile. It never has
the name of an Org file, of an archive or of an Emacs companion file, is never a file of
the loaded workspace nor a symbolic link, and has neither backup nor journal, because it
can be made again. A change made by another program between the last look and the rename
is overwritten, as for Org files (§3), here without a backup. A name that the workspace
would load but has not loaded yet is not refused the first time; once loaded it is.

A report exported as CSV has no mark, as its format has no place for one (M7-T02b).
`ExportFile.chosen` creates it at the path the user has just picked, and replaces an
existing file, by the same steps, only if the system asked about that very path. A file
that appeared since is kept. The names of Org files, the loaded files, any name that the
workspace would take, by the path given or the real one, under its roots as configured or
where they really are, symbolic links and orgami's data directory are refused. A hard
link to an Org file is refused by identity when that file is loaded; otherwise only the
chosen name is replaced and the Org file keeps its bytes. Nothing is exported under a dry
run, during a synchronisation or with preferences that are not valid.

orgami creates no folder in a workspace, except one that the preferences name for notes at
that moment, once the user has agreed (`WorkspaceFolder`, M8-T07): below an existing root,
never through a link that leads outside, never among the files of orgami, only the missing
elements of that path, never in a dry run. Nothing is replaced or deleted. A note is made
only in a folder whose name was flushed, also if an earlier attempt or another program has
made the folder. The system opener checks each address again (http, https or mailto, as
`WebAddress` makes it); `OtherProgramGuard` lists the files that may start another program.

Second wave:

- A capture that creates its file in a folder that the preferences name for notes has that
  folder flushed first, as a new note does. If the drive does not confirm it, nothing is
  written and the sheet keeps what was typed.
- What an event of the system calendar or of a calendar file says (title, place, times,
  calendar name) stays in memory and on the screen. It is never written to an Org file, an
  export, the state file, a log, an exception message, the diagnostics or a `toString`. A
  calendar name is in `preferences.toml` only if the user types it there. The system
  calendar is only read: the interface has no method to change it. Agents and tests use a
  fake and invented files only.
- The files of `calendar.ics` are opened for reading only, never written, locked, moved or
  created. Only regular files up to 20 MB are read. The path of an unreadable file is
  shown in the window and never logged. (Before M16 nothing was fetched from a network
  address; see below.)
- Native code (`java.lang.foreign`) and AWT are named in `orgami.app.platform` only
  (TESTING.md §7, A8 and A9), and no agent runs them, with one exception that the owner
  gave (DEC-052, 2027-01-01; below).

Other calendars (M16, DEC-052):

- The rule of the second wave covers the reminders of the system as it covers the events:
  what one says (title, notes, address, dates, the name of its list and of its account)
  stays in memory and on the screen. No interface has a method that changes a calendar, an
  event or a reminder, and the macOS code sends no selector that saves or removes
  (a guard of `checks`).
- **The network.** orgami reaches the network for one thing: a `GET` of the addresses of
  `[[calendar.subscription]]`, by `orgami.engine.calendars` and nowhere else
  (`TESTING.md` §7, A10). Nothing is ever sent but that request: no body, no cookie, no
  authentication, no header about the user or the machine beyond the name and version of
  orgami. `https` only, unless the subscription says `allow_http`; a redirect never leaves
  `https`. At most 20 MB, in a limited time. Git is apart: it is the system's executable.
- **The address is a secret**: it is read from `preferences.toml` and written nowhere: no
  log, no state file, no name of a file, no message of an exception, no report. A log
  names a subscription by 12 hexadecimal digits of the SHA-256 of its address.
- **The copy of a subscription** is the one file that holds what a calendar says:
  `calendars/<those 12 digits>.ics`, the bytes as received, and beside it what the server
  said of them, in the data directory, written by `ApplicationFile`, for its owner only
  where the system has such rights. It is removed when the subscription leaves the
  preferences, and so is what a write that was cut short has left in that directory. A
  dry run writes and removes none. It is not a backup and has none. `ApplicationFile`
  takes, beside a `.toml` file, only a name of 12 hexadecimal digits and `.ics` in a
  directory `calendars`: no calendar file of the user can be one (M16-T04).
- Agents and tests use fakes, invented files and a server on the loopback interface. No
  agent runs EventKit; no agent names an address outside the loopback interface and the
  reserved names (`M16.md`, rules).
- **The one native part that an agent may run** (owner, DEC-052, 2027-01-01): off the
  screen, loading EventKit as orgami loads it, asking the Objective-C runtime whether
  each class and each selector of `EventKitNames` exists, and reading the state of the
  permission for events and for reminders, a number each. It is one test, which runs only
  when it is asked for by name with its own property and never with `./og check`. It makes
  no store of EventKit, asks no permission, reads no calendar, list, event or reminder,
  and watches nothing; it reports numbers only (rows of the table, the two states). A
  guard of `checks` holds the list of what it may call.

**Files handed to the system (M10-T15, lead's decision).** Following an `attachment:` link
may hand a file to another program, which orgami does not control. The rule is a list of
what is allowed, never of what is forbidden: built in are pdf, plain text (txt, md, csv,
tsv, log, rtf), pictures (png, jpg, jpeg, gif, bmp, tif, tiff, webp, heic), documents
without macros (odt, ods, odp, docx, xlsx, pptx, epub), sound and film (mp3, m4a, wav,
flac, ogg, mp4, m4v, mov, mkv, webm), ics, vcf and eml. `attach.open_extensions` adds
extensions by the user's own choice; an extension of a program (a second, fixed list) is
an error of the preferences there and is never opened. The file must be a regular file
whose real path, links resolved, is inside the workspace, and the real path is what is
opened; the last extension counts; a name that ends in a dot or a blank, has no plain
extension or holds a bidirectional control character is refused. `LinkOpener.checked`
applies the rule again itself, so a caller cannot skip it. A refusal says why in the
place of the link; nothing about the file is logged. No test starts another program.
The second, fixed list also holds installers and packages, disk images, add-ins, queries
and databases of Office, parts of programs, links to other places and old help formats
(213 extensions); it only stops an extension that the user adds. Known limit, found by an
independent read (session M0-M9): on macOS a file may carry the attribute
`com.apple.LaunchServices.OpenWith`, set by the Finder's Open With for one file, and the
system then opens it in that program whatever its extension, as a double click in the
Finder does. orgami does not detect it: `UserDefinedFileAttributeView` sees only names that
start with `user.`, and reading the attribute needs a native call, which no agent may run
(below). `docs/limitations.md` says so; lifting it is the owner's decision. The marks of a
downloaded file (`com.apple.quarantine`, `Zone.Identifier`) are no reason to refuse: the
system asks its own question.

Showing a file or a folder in the file manager (`FileRevealer`, M10-T13) is the second
place that asks the system for something. It looks at the disk again just before, on
every system: a folder must be a folder (Linux is given its real path) and a file must
be there; otherwise no program is started and the window says so. No caller can skip
this look.

**The settings file (DEC-054, M17).** An export writes the user's settings to one file at a
place the user has just chosen, through `ExportFile.chosen`; an import reads such a file
and replaces settings of the application directory. Neither concerns an Org file: nothing
of this goes through the gate, because nothing of it may write an Org file, and the
architecture test A11 holds that. An import writes only `preferences.toml`, `places.toml`,
`state.toml`, `themes/<name>.css`, one stylesheet directly in the directory and
`imports/<instant>.toml`, all through `ApplicationFile`; a name that comes from the file is
a plain file name that every system takes, or the file is refused as a whole. Nothing of a
settings file is run, and no path of it is opened but to ask whether it exists. The file
is judged whole before anything is written; the settings in force are kept first
(`imports/`, the newest five), and the preferences are replaced only if they are still the
ones that were looked at and only by preferences without error; an invalid
`preferences.toml` is never overwritten, by an import either. A settings file holds what
the preferences name, the addresses of M16 included: it is, by the user's own command, the
second place where an address may be, and the copies in `imports/` the third, inside the
application directory. No text of a settings file, no path and no name of a palette goes
into a log, a message of an exception or a `toString`.

## 11. Proof obligations (tests that guard the invariants)

| Invariant | Guard (see TESTING.md) |
|---|---|
| S1, S2 | Round-trip on the fixture corpus, on generated documents and on random bytes; tiling assertion in the parser; corpus tool on real directories (counts only). |
| S3, S4 | Architecture test (no writer outside `store`); gate G1 unit tests with deliberately wrong plans; mutation tests on the gate. |
| S5 | Per-operation oracle cases; gate G4 tests. |
| S6, S7 | Interleaving tests with a scripted external writer between every pair of steps. |
| S8, S9 | Fault-injection file system: failure and simulated crash after each system call; assertion that the target equals old or new content. |
| S10 | Journal replay tests; undo round-trips; vault retention tests. |
| S11 | Concurrency stress on the coordinator. |
| S12 | One test per read-only condition. |

Each operation of `FIDELITY.md` ships with: oracle cases, a containment property test on
generated documents, and a "hostile neighbour" test where the surrounding text contains
look-alike structure (headline-like lines in blocks, drawer names in paragraphs, duplicate
titles).

## 12. Release criteria tied to safety

- Fuzzing of round-trip and of every operation has run for the duration set in `TESTING.md`
  without a finding.
- The fault-injection suite covers every step of §3.
- `./og corpus` on the owner's real directory reports zero round-trip differences, zero
  tiling errors, and the diagnostics the owner expects. Only counts and positions are shown.
- A dry-run mode exists: any operation can display its diff without writing. From the command
  line `./og apply` is a dry run unless `--write` is given: same plan, gate and policy, and no
  journal, backup or file is created. `--write` uses the coordinator, with a journal and
  backups in a directory that is named explicitly and is outside the Org files.
  `safety.dry_run = true` forbids it.
- What the application shows before it writes is what it writes (M13). The lines that a
  form or a sheet shows are those of a rehearsal made with the preferences "for the files"
  and the folders of that moment. When these change while it is open, the capture form ends
  its rehearsal and the sheet of the required properties rehearses again and shows the new
  lines; a change whose lines were shown with others is refused (`CLOSED`) and never
  written. A key that changes nothing in a file disturbs neither (`RehearsalTest`,
  `RequirementsTest`, `SeveralActionsTest`).
