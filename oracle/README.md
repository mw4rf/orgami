# Emacs oracle

Emacs executes the Org commands that orgami reproduces, and its output is committed as the
expected result (`plan/TESTING.md` §4, DEC-014).

- `./og oracle` regenerates everything with Emacs in a temporary directory and compares it with
  the committed files.
- `./og oracle --update` replaces the committed files. Review the difference before committing.
- `./og check` compares the Java code with the committed files. It needs no Emacs.

| Path | Content |
|---|---|
| `cases/<name>/` | one case of the operations family, see "Adding a case" |
| `cases/syntax/` | the syntax family: the headlines Emacs sees, see "Syntax family" |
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

1. Create `cases/<name>/`; the name uses `a-z`, `0-9` and hyphens. `syntax` is taken.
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

## Syntax family

Emacs lists the headlines of every Org file of `fixtures/` and of `cases/syntax/`, called sources.
The dump of `cases/syntax/tags.org` is `cases/syntax/tags.org.headlines`; the dump of
`fixtures/demo/demo.org` is `cases/syntax/fixtures/demo/demo.org.headlines`.

To add a syntax case:

1. Write `cases/syntax/<name>.org`, synthetic like every case, with titles that say what each
   headline shows. Write unusual bytes with `printf`. A fixture needs no copy: it is a source.
2. A source is read under `org-defaults`. If it needs another profile, add a line to
   `cases/syntax/profiles.txt`. Prefer `#+TODO:` in the file when only the keywords matter.
3. Run `./og oracle --update` and read the dump.

In Java, `SyntaxSource.all()` gives the sources and `SyntaxSource.dump()` a `SyntaxDump`.

### Format of a dump

UTF-8, one `name: value` per line. The header is followed by one block per headline, in document
order, each after a blank line. Fields come in this order; a field that Emacs does not find is
absent, and an empty value is written `name:`.

```
# Written by ./og oracle --update. Do not edit.
source: example.org
profile: org-defaults
active: TODO
done: DONE

headline: 2
line: 5
keyword: TODO
priority: A
title: Water the plants
tags: :garden:home:
SCHEDULED: <2024-02-29 Thu>
properties: ID Effort
element: planning 6-6
element: property-drawer 7-10
```

| Field | Value |
|---|---|
| `active`, `done` | keywords in force in the file, `#+TODO:` lines included |
| `headline` | level |
| `line` | line number in the file, from 1 |
| `keyword`, `priority` | absent when there is none |
| `comment` | `yes` when the title starts with `COMMENT` |
| `title` | always present; without the parts above |
| `tags` | tags of the line itself, never inherited ones |
| `CLOSED`, `DEADLINE`, `SCHEDULED` | raw timestamp, in this order whatever the order in the file |
| `properties` | keys of the property drawer as written; empty for an empty drawer, absent without drawer |
| `components-<field>` | see below |
| `element` | type, first and last line of an element, a container before its contents |

`\\` stands for a backslash and `\uXXXX` for a control character or an unusual or invisible space.
Values of properties and body text are never dumped. `element` lines are written for the sources of
`cases/syntax/` only; those before the first headline follow the header.

### Two readers in Org

The fields come from `org-element`, Org's parser: it reads headline, planning line and drawer
alike, and the tag, agenda and mapping functions of Org use it. Commands that show or edit a
headline (`org-get-heading`, `org-edit-headline`) match `org-complex-heading-regexp` instead, which
`org-heading-components` exposes. Where that reader gives another value, a `components-<field>` line
records it, empty when it finds nothing. In this Org the two differ on:

- a priority cookie that is not directly after the keyword or the stars and followed by a space:
  the parser takes it as the priority and drops the text before it from the title; the other reader
  leaves everything in the title (`priority-cookies.org`);
- `COMMENT`, which the other reader leaves in the title;
- a carriage return left at the end of a line in a file with mixed line endings
  (`mixed-line-endings.org`).

The parser reads priorities and planning keywords under the `case-fold-search` of its caller. With
Emacs's default, t, it accepts `[#a]`, and takes `deadline: <…>` for a `CLOSED` item. Dumps are made
with nil, as the other readers do; a test of the harness records the difference.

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
