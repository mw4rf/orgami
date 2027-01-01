# Command line

The packaged application has no command line. Everything on this page needs a checkout of the source
code of orgami, and a JDK 25.

## `./og apply`: one change, from a terminal

`./og apply` makes one change to one entry, with the same operations, the same checks and the same
gate as the application. The window can do the same; this is for scripts and for trying a change.

```
./og apply <folder> <operation> <entry> [arguments]
```

An entry is `FILE:LINE`, where the line is that of its title, counted from 1, or `id:` and its ID.
Some operations take a whole `FILE`. Paths start at the folder. `./og apply --help` lists the
operations and their arguments.

```
./og apply ~/org set-state inbox.org:12 --state DONE
./og apply ~/org refile-entry inbox.org:12 --to garden.org:3
./og apply ~/org archive-add inbox.org:12
```

These came with version 1.1.0. Most are about a whole file:

| Operation | Arguments | Effect |
|---|---|---|
| `rename-file` | `FILE --to FILE` | Renames or moves a file, into a folder that exists. The links follow, unless you add `--leave-links` |
| `trash-file` | `FILE` | Puts a file in the trash of the folder given with `--data` |
| `rename-tag` | `FILE --tag TAG --to TAG` | Renames a tag in one file |
| `remove-tag` | `FILE --tag TAG` | Removes a tag from one file |
| `rename-keyword` | `FILE --keyword WORD --to WORD` | Renames a state in one file. Without `--in-preferences`, only a file that declares its keywords changes |
| `toggle-ordered` | an entry | Sets or removes the property `ORDERED` |

The Journal added one, which has no entry to name:

| Operation | Arguments | Effect |
|---|---|---|
| `carry-over` | `[--days N]` | Moves the open tasks without a date of the notes of earlier days to the note of today. `N` is how many days it goes back; without it, `notes.daily.carry_over_days`. It is done whatever `notes.daily.carry_over` says, as you ask for it |

```
./og apply ~/org rename-file notes/oak.org --to notes/trees/oak.org
./og apply ~/org rename-tag inbox.org --tag shop --to errand
```

## Its safety rules

- **It is a dry run.** Without `--write`, it only reads. It says whether the change would be made,
  and creates nothing anywhere.
- **It prints no text of your files**: paths, line numbers, counts and checksums only. With `--diff`
  it also prints the difference. That is your own text, for your own terminal: do not paste it into
  a report.
- **It does not know your preferences.** It uses the defaults of Org unless you name the file:
  `--preferences "$HOME/Library/Application Support/orgami/preferences.toml"`. If you use settings
  of your own, always do this.
- **To write, say where the backups go**: `--write --data <folder>`. The folder must be outside the
  folder of the Org files. It gets its own `backups` and `journal`.
- `--write` is refused if the preferences ask for a dry run.
- A file that Emacs holds is treated as `emacs.lock_files` says. `--despite-lock` goes on in spite of
  `"refuse"`.
- If an operation has a question, such as a note, nothing is written: the command says which option
  answers it.

Close orgami before you write with `./og apply`. The two see each other only if they use the same
data folder.

The exit status is 0 if the change is planned, written or not needed, 1 if it is refused or an
answer is missing, and 2 if the arguments are wrong.

## `./og corpus`: a report on a folder

`./og corpus <folder>` reads a folder of Org files, writes nothing and prints counts only: whether
orgami reads each file without loss, and what it finds in them. It is a good check before a first
use. It takes `--preferences <file>` too.

## `./og history`: the versions of a file

`./og history <folder> <FILE>` lists the versions of one file, the newest first: the file as it is if
it differs from the last commit, the commits of git that changed it, also under its earlier names,
and the backups of orgami that are in no commit. It writes nothing.

```
./og history ~/org garden.org --limit 20
./og history ~/org garden.org --data "$HOME/Library/Application Support/orgami"
```

- Each line has the kind (`now`, `commit` or `backup`), the time in UTC, the start of the name of the
  commit, the start of the SHA-256 of the content, and counts of what changed since the version before:
  tasks done, entries added, removed and moved, dates changed, passages of text changed.
- It prints no text of your files, and neither the words nor the author of a commit.
- `--data` says where orgami keeps its backups. Without it, there are no backups in the list.
- `--limit` says how many versions, 100 if you do not say.
- It takes `--preferences <file>` too. The words that mean "done" come from there.
- For a folder that is in no git repository it says so, and lists the backups only.

The exit status is 0, 1 if git or the backups could not be read, and 2 if the arguments are wrong.

## `./og settings`: the settings in one file

`./og settings` carries your settings from one computer to another in one text file, as the application
does: the preferences as you wrote them, your palettes, your stylesheet, the pinned files and the
arrangement of the window. The file is TOML. It names your folders, your projects and your calendars:
keep it as you keep `preferences.toml`. [The settings file](settings-file.md) says what it holds and what
becomes of it.

```
./og settings check settings.toml
./og settings export --data "$HOME/Library/Application Support/orgami" settings.toml
./og settings import settings.toml --data "$HOME/Library/Application Support/orgami"
./og settings import settings.toml --data "$HOME/Library/Application Support/orgami" --write
```

`--data` is the folder where orgami keeps its own files. There is no default, so that no command reads or
changes your settings unless you name them.

- **`check <FILE>`** says whether an import would take the file. It prints the version of orgami and the
  system that wrote it (a file that this command made does not say the system), the size of each part, how
  many keys this orgami does not know, and how many errors, warnings and notes the preferences have. If the
  file is refused, it says why, with the line and the column.
- **`export --data DIR <FILE>`** writes the settings of the folder to a new file, and prints the same
  counts, and what was left out. `--replace` replaces a file that is there. It writes no Org file, no file
  of your workspace and nothing in the folder of orgami. Preferences with an error are not exported.
- **`import <FILE> --data DIR`** says what would change: how many settings are added, removed and changed,
  how many paths are not on this computer, and which files would be written. **It writes nothing without
  `--write`.** With `--write`, it first keeps the settings of before in `imports/` of the folder, as a
  settings file that you can import again, then writes, and says what it has written.
  - `--only palettes,stylesheet` imports some parts only. The parts are `preferences`, `palettes`,
    `stylesheet`, `pinned` and `arrangement`.
  - `--root 'OLD=NEW'` says where a folder of the workspace is here, and every path under it follows. `OLD`
    is the folder as the file writes it, up to the first `=`; `NEW` is a whole path, or starts with `~/`.
    Keep the quotation marks, and repeat the option for another folder. The command calls a folder that is
    missing "root 2" if it is the second one of `workspace.roots`.

`--home DIR`, for `export` and `import`, says which folder `~` stands for in the settings. Without it, that is
the folder of your account. Use it with the settings of another account, or to try an import in folders made
for it: no path that starts with `~` is then looked for in your own folder. The folder must exist.

```
./og settings import settings.toml --data trial/orgami --home trial/home --write
```

**Close orgami before you import.** The application has the pinned files and the arrangement in memory, and
would write over them.

It prints no setting, no path, no name of a palette and no text, and it does not repeat what you typed.
What is wrong in the preferences is told by its line and column in `preferences.toml`; the Preferences
window has the words.

The exit status is 0, 1 if the file or the settings are refused or something could not be written, and 2 if
the arguments are wrong.

## `./og fuzz`: a trial of the parser

`./og fuzz` makes texts at random and checks that orgami reads them without loss. It touches no file of
yours. `--target diary` tries the [computed dates](using.md#anniversaries-computed-dates-and-holidays)
alone; the other targets are `parser`, `inline`, `timestamp`, `codec`, `all` and `operations`.
`--minutes N` says how long.

The other commands of `./og` are for working on orgami itself. They are in the
[README of the project](../README.md).

Nothing on this page is planned for the packaged application, so there is no list here of what is
missing.
