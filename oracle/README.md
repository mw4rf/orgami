# Emacs oracle

Emacs executes the Org commands that orgami reproduces, and its output is committed as the
expected result (`plan/TESTING.md` §4, DEC-014).

- `./og oracle` regenerates everything with Emacs in a temporary directory and compares it with
  the committed files.
- `./og oracle --update` replaces the committed files. Review the difference before committing.
- `./og check` compares the Java code with the committed files. It needs no Emacs.

| Path | Content |
|---|---|
| `cases/<name>/` | one case, see below |
| `cases/versions.txt` | the build that produced the expectations |
| `org-defaults.txt` | Org's default value of each variable of `plan/CONFIG.md` §12 |
| `profiles/` | preferences under which cases run |
| `lisp/`, `run.sh` | the harness; its own tests run at the start of every `./og oracle` |

## Which Emacs

The first `emacs` on `PATH`, on macOS and Linux alike, with the Org it ships. The harness installs
nothing and does not look for other copies; the first line of `emacs --version` tells which one
you get. It needs Emacs 29 or later (`--init-directory`); only the build recorded in
`versions.txt` has been tried.

| Variable | Effect |
|---|---|
| `ORGAMI_EMACS` | another Emacs, a name or a path |
| `ORGAMI_ORG_LISP` | the `lisp` directory of another Org, the one that holds `org.el`. In a source checkout, run Org's own `make autoloads` first. |

On macOS an application bundle that is not on `PATH` is reached through its executable:

```
ORGAMI_EMACS=/Applications/Emacs.app/Contents/MacOS/Emacs ./og oracle
```

## Results

| Message | Meaning | Exit status |
|---|---|---|
| `no difference` | same files, same build | 0 |
| `VERSION MISMATCH` alone | same files from another build: a warning | 0 |
| `EXPECTATION DIFFERENCE`, `MISSING`, `OBSOLETE` | Emacs no longer produces the committed file | 1 |
| both | the change may come from Emacs or Org: an upgrade to review (DEC-014) | 1 |
| wrong usage | | 2 |
| Emacs is missing or failed | nothing was compared | 3 |

A mismatch alone does not fail because the build date and the system configuration differ on every
other machine, while the text Emacs writes should not.

`versions.txt` records the Emacs version, build time (UTC), repository revision (`nil` when the
build does not know it), system configuration, and Org's version string without its installation
path. Every `--update` regenerates all cases, so the record holds for all of them.

## Adding a case

1. Create `cases/<name>/`; the name uses `a-z`, `0-9` and hyphens.
2. Write `input.org`. Synthetic text only, never real data, not even shortened (DEC-017).
3. Write `case.el`, one property list, read as data and never evaluated:

   ```elisp
   (:time "2024-02-29 14:05"             ; frozen time, UTC, seconds optional
    :target "Water the café plants"      ; title of the headline, which must be unique
    :command org-todo
    :arguments ("DONE")
    :settings "log.done = \"time\""      ; optional TOML, on top of each profile
    :profiles (org-defaults sample-preferences))
   ```

4. Run `./og oracle --update` and read what Emacs wrote.

`expected.org` is the result under the first profile. Another profile gets
`expected.<profile>.org` only when its result differs.

Profiles are the files of `profiles/`, plus `sample-preferences`, which is
`fixtures/demo/preferences.toml`.

## Adding a setting

Fill in the row of the variable in `orgami-oracle-settings` (`lisp/orgami-oracle-settings.el`):
Org variable, converter, preference keys. The same table produces `org-defaults.txt`. A variable
without a converter is only dumped. Such a setting is ignored when it comes from a profile, and
refused when a case names it in `:settings`.

Emacs reads the preferences itself, with a small strict TOML reader (`lisp/orgami-oracle-toml.el`):
the build has no TOML library yet (DEC-018), a generated settings file would be one more thing to
keep in step, and a reader independent of the application cannot share its mistakes. It stops on
any syntax it does not know.

## What keeps the result reproducible

- **Isolation.** Emacs starts with `-Q --batch` and an empty environment, in a temporary directory
  that is also its home. It works on copies and is never given the path of the repository. It
  refuses to run if `~` or its own directory is elsewhere.
- **Environment.** Locale `C`, zone UTC, English day names, UTF-8, fixed user and host names.
- **Clock.** Org reads the time through Emacs primitives, either `current-time` or a nil time
  argument. The harness redefines both. Native-compiled Lisp sees such a redefinition only through
  trampolines that Emacs compiles at run time, which needs a C tool chain; without them it reads
  the real time, silently. So trampolines are off and Org is loaded as byte code. Before each case
  the harness checks that the usual ways of reading the clock give the time of the case.
- **Log records.** Org writes them from `post-command-hook`, which batch mode never runs; the
  harness runs it after the command.
- **Output.** The buffer is written as the command left it, without the changes that saving would
  add, such as a final newline.

Known limits: commands that wait for a typed note are refused; identifiers produced by `org-id`
are random, so a case cannot create one yet; Lisp preloaded in Emacs stays native, so a preloaded
function that reads the clock itself would see the real time.
