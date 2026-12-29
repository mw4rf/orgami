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

The other commands of `./og` are for working on orgami itself. They are in the
[README of the project](../README.md).

Nothing on this page is planned for the packaged application, so there is no list here of what is
missing.
