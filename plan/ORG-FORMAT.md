# ORG-FORMAT — What the application reads

Reference: the Org syntax document, <https://orgmode.org/worg/org-syntax.html>, and the Org
manual. Where this document and Emacs disagree, Emacs is right and this document is fixed.

Two layers are distinguished throughout:

- **Syntax**: how text is split into nodes. It must be total and lossless (SAFETY S1, S2).
- **Semantics**: what the nodes mean for lists, calendar and editing (keywords, dates,
  inheritance). It depends on the effective settings (`CONFIG.md`).

## 1. Tree model

The document is a tree of nodes; each node is a span of the source text; children tile their
parent. Node kinds:

```
Document
  ZerothSection?            text before the first headline
  Entry*                    a headline and everything up to the next headline of
                            the same or a higher level
    HeadlineLine            one line
    PlanningLine?           only directly after the headline line
    PropertyDrawer?         only directly after headline or planning line
    Section?                body: sequence of elements
    Entry*                  children
```

Elements inside a section: `Drawer` (including `LOGBOOK`), `Block` (`#+begin_x` … `#+end_x`),
`Keyword` (`#+KEY: value`), `Comment`, `List` with `Item`s, `Table`, `FixedWidth`,
`HorizontalRule`, `FootnoteDefinition`, `Clock`, `Paragraph`, `BlankLines`.
Anything else is a `Paragraph`. There is no error node and no failure.

Inline objects are parsed on demand, for display and for specific operations: timestamps,
links, emphasis, statistics cookies, targets, footnote references, entities, macros.

Only headlines, planning lines and property drawers are context-free in Org. In particular a
line starting with one or more `*` followed by a space is a headline wherever it appears, even
between `#+begin_` and `#+end_` lines.

## 2. Headline line

```
STARS SP [KEYWORD SP] [PRIORITY SP] [COMMENT SP] TITLE [SP+ TAGS] [trailing spaces]
```

- `STARS`: one or more `*` at column 0, followed by a space. The count is the level.
- `KEYWORD`: the first word, if and only if it is a keyword of the effective settings of the
  file. Case-sensitive. An undeclared upper-case word is title text (DEC-009).
- `PRIORITY`: `[#X]` directly after the keyword (or after the stars). `X` is a letter or a
  number within the configured range. **Verify** how Emacs treats a cookie that is not in
  first position; the demo file contains `DONE FACTURER [#A] Préparer…`, where `FACTURER` is
  title text and the cookie follows it.
- `TITLE`: the rest, parsed for inline objects when displayed.
- `TAGS`: `:tag1:tag2:` at the end of the line, preceded by at least one space. Tag
  characters are alphanumerics (any script), `_`, `@`, `#`, `%`. The demo file uses accented
  tags (`:écritures:`, `:procédure:`, `:délai:`) and upper-case tags (`:PE:`, `:PT:`).
- Trailing whitespace after the tags or the title is part of the line and preserved; the
  demo file has two such lines.
- Statistics cookies (`[6/6]`, `[50%]`) are inline objects of the title.

## 3. Planning line

Directly after the headline line, a line made of one or more `KEYWORD: TIMESTAMP` pairs with
`KEYWORD` in `SCHEDULED`, `DEADLINE`, `CLOSED`. The order of pairs is free and preserved; the
demo file contains `CLOSED … DEADLINE … SCHEDULED`, `CLOSED … SCHEDULED … DEADLINE`, and
single pairs.

A line of the same shape elsewhere in the body is **not** a planning line. The demo file has
one (`CLOSED: … DEADLINE: … SCHEDULED: …` below a paragraph). It is a paragraph. **Verify**
with the oracle whether the Emacs agenda shows the timestamps of such a line; the application
shows what Emacs shows.

## 4. Timestamps

```
<2026-12-02 Wed>                      active, date
<2026-12-02 Wed 13:00>                active, date and time
<2026-12-02 Wed 13:00-18:00>          active, time range within a day
<2026-12-16 Wed +1m>                  repeater: +N, ++N, .+N with unit h d w m y
<2026-12-16 Wed -3d>                  warning (deadline) or delay (scheduled) cookie
<2026-12-16 Wed +1m -3d>              both
<2026-12-01 Tue>--<2026-12-03 Thu>    date range
[2026-12-05 Sat 21:44]                inactive (CLOSED, logbook, notes)
<%%(diary-float 12 5 2)>              diary sexp: preserved, displayed as text, not evaluated
```

- The day name is any run of characters that are not whitespace, digits, `+`, `-`, `]` or
  `>`. It is not validated on reading. The demo file contains French abbreviations (`Lun`,
  `Mar`, `Ven`) beside English ones. A timestamp the application rewrites gets the day name
  of the configured locale, as Emacs does; untouched timestamps keep theirs.
- Dates are local and floating: no time zone.
- Implausible dates are valid: the demo file has `<1970-01-15 Thu>`.
- A `DEADLINE` may carry a time range (demo file: `DEADLINE: <… 09:00-12:00>`).

## 5. Drawers

```
:NAME:
contents
:END:
```

- `PropertyDrawer`: `:PROPERTIES:` directly after the headline or its planning line. It
  contains node properties `:KEY: value` or `:KEY+: value`. Keys are case-insensitive for
  lookup and preserved as written.
- A `:PROPERTIES:` drawer anywhere else is an ordinary drawer; its lines are not properties
  of the entry (demo file: a stray drawer with `:DURATION: 60`).
- `:ID:` values are opaque strings; the demo file has lower-case and upper-case UUIDs. The
  usual layout `:ID:` followed by seven spaces comes from the property format `%-10s %s`.
- `LOGBOOK` (name configurable) holds state changes, notes, rescheduling records and clock
  lines. Records are list items; a note continues on following indented lines after `\\`.
- An unterminated drawer is not a drawer: its opening line is a paragraph line.

Special properties with meaning for the application: `ID`, `CATEGORY`, `ARCHIVE`,
`LAST_REPEAT`, `REPEAT_TO_STATE`, `STYLE`, `COOKIE_DATA`, `ORDERED`, `Effort`. Properties
declared in preferences (`CONFIG.md` §6) get a type but no built-in meaning. Unknown
properties are displayed and editable as text.

## 6. Clock lines

```
CLOCK: [2026-03-21 Sat 07:26]--[2026-03-21 Sat 09:13] =>  1:47
CLOCK: [2026-03-21 Sat 07:26]
```

Read everywhere in a section, usually inside `LOGBOOK`. Duration is displayed; the stored
text is preserved.

## 7. File-level settings

Read from keyword lines, usually in the zeroth section:

| Keyword | Meaning |
|---|---|
| `#+TITLE:` | Display name of the file |
| `#+CATEGORY:` | Default category of entries below it |
| `#+FILETAGS:` | Tags inherited by every entry |
| `#+TODO:`, `#+SEQ_TODO:`, `#+TYP_TODO:` | Keyword sequences for this file; they replace the preferences for the file |
| `#+TAGS:` | Tags offered for this file |
| `#+PRIORITIES:` | Highest, lowest, default priority |
| `#+PROPERTY:` | Default property values, `NAME_ALL` lists |
| `#+ARCHIVE:` | Archive location |
| `#+STARTUP:` | Initial folding and other options (`show2levels`, `overview`, `logdone`, …) |
| `#+LINK:` | Link abbreviations |

A file-level property drawer in the zeroth section (file `:ID:` for linked notes) is
supported. Keyword lookups are case-insensitive.

## 8. Links

| Form | Handling |
|---|---|
| `[[id:UUID][text]]` | Resolved through the workspace ID index |
| `[[file:path.org::target][text]]`, `[[file:path]]` | Relative to the containing file; search option kept |
| `[[*Heading]]`, `[[#custom-id]]`, `[[target]]` | Internal; fuzzy targets resolved as Emacs does (**Verify** order of resolution) |
| `[[https://…][text]]`, `mailto:` and other external schemes | Opened by the system |
| plain `https://…`, `<https://…>` | Recognised for display |

Unresolved links are shown as such and never rewritten.

## 9. Semantics

- **Keyword state**: each keyword is "active" or "done" according to its sequence (the `|`
  separator). An entry without keyword is not a task.
- **Tag inheritance**: an entry has its own tags plus those of its ancestors and the file
  tags, unless a tag is excluded from inheritance by the settings. The demo file sets tags on
  structural headings (`:procédure:`, `:important:`).
- **Category**: nearest `:CATEGORY:` property up the tree, else `#+CATEGORY:` (the last one
  above the entry), else the file name. The demo file defines categories at three levels,
  with `/`, `-` and `_` in values.
- **Property inheritance**: off unless configured per property.
- **Scheduled, deadline, closed**: from the planning line. Plain active timestamps in the
  title or body are calendar occurrences of the entry too.
- **Repeaters**: an occurrence series; see `FIDELITY.md` F02 for the effect of completing one.
- **Archived, commented**: the `ARCHIVE` tag and the `COMMENT` keyword hide an entry from
  lists by default.

Semantics never loosens syntax: an entry "done" by keyword but without `CLOSED`, and a
`CLOSED` earlier than `SCHEDULED`, are valid and are displayed as found (both occur in the
demo file).

## 10. Interpreted beyond structure, and what is only preserved

Interpreted in v1 (DEC-034):

- **Lists**: unordered, ordered and description items, nesting by indentation, checkboxes
  `[ ]`, `[X]`, `[-]`, and statistics cookies on the parent item or headline.
- **Tables**: rows and cells for display, navigation and alignment. Horizontal rules
  recognised. `#+TBLFM:` lines and formula cells are preserved and never evaluated.
- **Source blocks**: the language after `#+begin_src` selects syntax highlighting. Header
  arguments are preserved. Nothing is executed; results blocks are ordinary text.

Preserved as text only: Babel results and calls, dynamic blocks, inline tasks, LaTeX
fragments, export settings, macros, citations, radio targets, column view definitions,
table formulas.

## 11. Open points

| Id | Question | Resolved by |
|---|---|---|
| V-01 | Priority cookie not directly after the keyword | M2-T03, oracle |
| V-02 | Agenda treatment of planning-shaped lines in the body | M2-T07, oracle |
| V-03 | Exact tag character class in the pinned Org version | M1-T05, oracle |
| V-04 | Fuzzy link resolution order | M8-T05, oracle |
| V-05 | Effect of `#+TODO:` lines placed after the first headline | M2-T02, oracle |
| V-06 | Whether a drawer may contain a headline-like line (it cannot: headlines win) and how Emacs displays the remainder | M1-T06, oracle |
