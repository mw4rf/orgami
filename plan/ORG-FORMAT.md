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
  file and is followed by a space or the end of the line (a tab does not count).
  Case-sensitive. An undeclared upper-case word is title text (DEC-009).
- `PRIORITY`: `[#X]`. `X` is a capital letter A–Z or a number 0–64 without leading zero; the
  configured range is not checked on reading. The first valid cookie anywhere on the line is
  the priority (V-01, oracle `syntax/priority-cookies.org` and
  `priority-set-after-title-word`: Org's parser, the command `org-priority` and the agenda
  all use `org-priority-regexp`). When the cookie is in first position, directly after the
  keyword or the stars, the title starts after it. When words precede it, as in the demo
  file's `DONE FACTURER [#A] Préparer…`, the entry has priority A and the cookie stays in
  the title as written: orgami never drops the words before it, which Org's parser does and
  `org-get-heading` does not. Lower-case `[#a]` is a priority too, as for Emacs's parser
  and commands under its default case folding (`org-priority` replaces it, oracle
  `priority-add-lower-case`, `syntax/letter-case.org`), and another one than `[#A]`: its
  value is the character's, 97, so the engine ranks it below every capital. Emacs's agenda
  alone does not fold case and sorts such an entry as if it had no cookie; orgami reports
  the cookie as a diagnostic instead of imitating that (V-07, DEC-038).
- `TITLE`: the rest, parsed for inline objects when displayed.
- `TAGS`: `:tag1:tag2:` at the end of the line, preceded by at least one space or tab and
  followed only by spaces and tabs. Tag characters are the Unicode categories L, M, Nl and
  Nd, and `_`, `@`, `#`, `%` (V-03, oracle `syntax/tags.org`; Org: `org-tag-group-re`). One
  other character makes the whole group title text; `:a::b:` is a group with an empty tag.
  The demo file uses accented tags (`:écritures:`, `:procédure:`, `:délai:`) and upper-case
  tags (`:PE:`, `:PT:`). In a file with mixed line endings Emacs keeps the carriage return
  as a character of the line, so a tag group before it is title text.
- Trailing whitespace after the tags or the title is part of the line and preserved; the
  demo file has one such headline (line 1394).
- `COMMENT`: the entry is commented when the text that follows the priority cookie, wherever
  the cookie is, or the keyword when there is no cookie, starts with `COMMENT` followed by a
  space or the end of the line. So `* COMMENT [#A] x` has priority A and is not commented,
  and `* x [#A] COMMENT y` is commented (probed in Emacs by M1-T03; the oracle case comes
  with M1-T05).
- A byte order mark is the first child of the document; a headline may follow it directly.
- Statistics cookies (`[6/6]`, `[50%]`) are inline objects of the title.

## 3. Planning line

Directly after the headline line, a line that starts, after optional indentation, with
`SCHEDULED:`, `DEADLINE:` or `CLOSED:` (oracle `syntax/planning.org`). It normally holds one
or more `KEYWORD: TIMESTAMP` pairs; other text on it is preserved, an item may lack its
timestamp, and the last of a repeated item counts. The order of pairs is free and preserved;
the demo file contains `CLOSED … DEADLINE … SCHEDULED`, `CLOSED … SCHEDULED … DEADLINE`, and
single pairs.

Planning words are found in any letter case and keep their own kind; an item records
whether its word is in capitals (V-07, DEC-038, oracle `syntax/letter-case.org`). The
readers of Org disagree on `deadline: <…>`, and orgami follows each where it matters:
operations read all items, as Org's commands do (`org-deadline` replaces it by
`DEADLINE: …`; the last item of a kind is the one read, the first the one a command
replaces); what is displayed by date reads only the items in capitals, and none if the first
word of the line is not in capitals, as Emacs's agenda does; a diagnostic reports the line.
Org's parser gives `CLOSED` for every word not in capitals; orgami does not follow it.

A line of the same shape elsewhere in the body is **not** a planning line. The demo file has
one (`CLOSED: … DEADLINE: … SCHEDULED: …` below a paragraph). It is a paragraph. The Emacs
agenda shows its active timestamps as plain timestamps: on their dates, without warning or
carry-forward, whatever the skip settings of scheduled and deadline items (V-02, oracle
`agenda/planning-in-body.org`). The application does the same.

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
<%%(diary-float 12 5 2)>              diary sexp: preserved; its days are computed for a closed list of forms
```

**Computed dates** (DEC-043, M10-T20). A diary expression, in a timestamp or on a `%%(…)`
line, is never evaluated. Seven forms are read as data: `org-anniversary`,
`diary-anniversary`, `diary-float`, `diary-block`, `diary-cyclic`, `diary-date` and
`org-class`, with whole numbers, `t`, `nil` and lists of numbers as arguments, on one
line. Their days are those of the oracle (`oracle/cases/agenda/diary-*.org`, in the three orders), leap years
and the three orders of `calendar-date-style` included. Any other form, a symbol or a
nested call as argument, or a `format` directive other than `%d` in the text, is listed
as not evaluated and gets a notice. No operation writes or changes an expression; an
entry whose date is computed cannot be moved in a calendar.

- The day name is any run of characters that are not whitespace, digits, `+`, `-`, `]` or
  `>`. It is not validated on reading. The demo file contains French abbreviations (`Lun`,
  `Mar`, `Ven`) beside English ones. A timestamp the application rewrites gets the day name
  of the configured locale, as Emacs does; untouched timestamps keep theirs.
- Dates are local and floating: no time zone.
- Implausible dates are valid: the demo file has `<1970-01-15 Thu>`. Impossible ones are
  timestamps too (`<2026-02-30>`, an hour past 24): the digits are kept as written and have
  no calendar value. The day name may be missing; extra words are kept; habit repeaters
  (`.+2d/4d`) and first-occurrence warnings (`--3d`) are read.
- A formatter writes the usual spelling (`9:05` becomes `09:05`); when the value did not
  change, the original text is kept (`formatOver`).
- A `DEADLINE` may carry a time range (demo file: `DEADLINE: <… 09:00-12:00>`).
- An inactive timestamp names its day, or each day of its range; a repeater adds none.
  `agenda.inactive_timestamps`, the query `inactive:` and Linked to this day read it
  (oracle `agenda/inactive-*.org`). The agenda also lists clock ranges; the last two do
  not read clock lines. An inactive date just before a range on the same line can become
  its start, as in Org: the key can alter an active range, which is why the reminders
  look for their dates without it (M14-T03).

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
- A drawer ends at the next `:END:` of the same section, whichever drawer it was meant for;
  drawers do not nest. Without one before the next headline (headlines win), the opening
  line is paragraph text, as is an `:END:` that closes nothing (V-06, oracle
  `syntax/drawers.org`).
- A `:PROPERTIES:` drawer in legal position that holds a line which is not `:KEY:` or
  `:KEY: value` is an ordinary drawer (oracle `syntax/property-drawers.org`).
- Drawer names are made of word characters (letters, digits, `'`, `$`, `%`), `-` and `_`;
  `@` and `.` are not allowed (oracle `syntax/drawers.org`).
- The file's own property drawer, before the first headline, may follow blank lines and one
  comment. The commands of Org write it at the top of the file, above the keyword lines and
  directly below a comment there, and do not find one that follows a blank line (oracle
  `property-file-level*`): orgami reads such a drawer and refuses to change it.
- Org's parser also accepts blank lines between the planning line and the property drawer;
  orgami requires the drawer directly after (known difference, M1-T06).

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
text is preserved. A clock line may hold a duration alone; a duration after a single
timestamp makes the line paragraph text; `clock:` in lower case is a clock (probed in Emacs
at M1-T06, not yet oracle cases).

## 7. File-level settings

Read from keyword lines, usually in the zeroth section:

| Keyword | Meaning |
|---|---|
| `#+TITLE:` | Display name of the file |
| `#+CATEGORY:` | Default category of every entry of the file; the last line wins, and a `:CATEGORY:` in the file-level drawer wins over it |
| `#+FILETAGS:` | Tags inherited by every entry |
| `#+TODO:`, `#+SEQ_TODO:`, `#+TYP_TODO:` | Keyword sequences for this file; they replace the preferences for the file. They apply to the whole file wherever they stand, and add up: `TYP_TODO` lines, then `TODO`, then `SEQ_TODO`. A keyword done in one sequence is done everywhere. Without `\|`, the last keyword is done. An empty line leaves the file without keywords. The suffix in parentheses is not part of the keyword (V-05, oracle `agenda/todo-*.org`) |
| `#+TAGS:` | Tags offered for this file. `[ g : a b ]` and `{ g : a b }` make `g` the parent of a group (M10-T23): a search for `g` finds `a` and `b` too, at any depth, as whole words and whatever their letter case, as Org does (oracle family `groups`); groups of the preferences and of all listed files add up. A group written over two lines is read as one |
| `#+PRIORITIES:` | Highest, lowest, default priority; the first line wins |
| `#+PROPERTY:` | Default property values, `NAME_ALL` lists; seen by entries only for properties declared inheritable |
| `#+ARCHIVE:` | Archive location; the first line wins |
| `#+SETUPFILE:` | Emacs reads settings from the named file. Not followed in v1: the line is preserved and reported as a diagnostic (M2-T11), because the file's keywords may then differ from what Emacs uses |
| `#+STARTUP:` | Initial folding and other options (`show2levels`, `overview`, `logdone`, …) |
| `#+LINK:` | Link abbreviations |

A file-level property drawer in the zeroth section (file `:ID:` for linked notes) is
supported. Keyword lookups are case-insensitive.

## 8. Links

| Form | Handling |
|---|---|
| `[[id:UUID][text]]` | Resolved through the workspace ID index |
| `[[file:path.org::target][text]]`, `[[file:path]]` | Relative to the containing file; search option kept |
| `[[*Heading]]`, `[[#custom-id]]`, `[[target]]` | Internal; fuzzy targets resolved as Emacs does (V-04, below) |
| `[[https://…][text]]`, `mailto:` and other external schemes | Opened by the system |
| plain `https://…`, `<https://…>` | Recognised for display |

Unresolved links are shown as such and never rewritten.

**Resolution** (M8-T05, oracle `links/`; Org's default settings). Letter case never matters
inside a file, and the first match in the text wins.

- `[[text]]`: a target `<<text>>`, else an element named by `#+NAME: text`, else a headline
  with that title, wherever they stand in the file. Text of the body is never found: Emacs
  proposes to create a heading instead.
- `[[*Title]]`: headlines only. The whole title must match. Keyword, priority directly after
  it, `COMMENT`, tags and statistics cookies are ignored in the headline, not in the link;
  blanks count as one. A priority elsewhere, link markup and emphasis are part of the title.
- A target counts in a title, a paragraph, a term, a cell, a verse block, a drawer and the
  caption of an element; not in a comment, a source block, verbatim or the description of a
  link. A radio target does not count.
- `#+NAME:` counts when it is followed by spaces (no tab) and stands directly above an
  element; not above a blank line, a headline, a comment or a clock. Of two in a row, the
  last counts.
- `[[#id]]`: the first `CUSTOM_ID` line of a property drawer. Blanks inside the value
  matter. In the drawer before the first headline it means the file.
- `file:path::search`: the search is one of the above, or a line number (0 is line 1, too
  large is the end of the file). An empty path is the file itself. `[[other.org]]` without
  `./` or `file:` is a fuzzy link, not a file.
- `id:x`: the entry, or the file when the identifier is in its first drawer. Letter case
  matters between files, not within the file of the link. `id:x::search` searches the entry
  and its children, or the whole file; a number is text there.

Where orgami does not follow Emacs (`LinksDumpTest.DEVIATIONS` lists them link by link):

| Links | What Emacs does | What orgami does |
|---|---|---|
| A heading that does not exist (`asks: create`) | Proposes to create it | Reports the link unresolved, creates nothing |
| `links/ids`: an identifier that two entries have | Takes the first entry of the file it read first; in a session this depends on the agenda files and on what is open | `DUPLICATE_ID` |
| `links/ids`: identifiers that differ only by letter case | Within one file takes the first entry; between files each link opens its own entry | Within one file `DUPLICATE_ID`, every `:ID:` line of a drawer counting by itself, and the list of problems reports them by the same rule (`WorkspaceIndex.linkedBy`); between files as Emacs |
| `links/files`: a file that does not exist | Visits an empty buffer for an `.org` file; an error for a PDF | `NOT_A_WORKSPACE_FILE` with the path, creates nothing |
| `links/files`, `links/demo`: a directory, a file left out of the workspace, a path outside the roots | Opens it, or an empty buffer | `NOT_A_WORKSPACE_FILE` or `OUTSIDE_WORKSPACE` with the path; nothing is read |
| `links/files`: `file+sys:` | Gives the file to the system, forgets the search | Resolves it like `file:` |
| `::/regexp/`, `::(ref)` | Shows a sparse tree; goes to the line of code | `UNSUPPORTED_SEARCH` |
| `links/ids`: `ID:` in capitals | Does nothing | Resolves it like `id:`, as the index does |
| `links/abbreviations`: an abbreviation of `#+LINK:` | Expands it | Expands it, with the lines of the link's own file |
| `links/abbreviations`: an abbreviation that names a function, `%(…)` | Runs it if it is safe, else warns and looks for the text | `COMPUTED_ABBREVIATION`; no function is run |

Identifiers come from the workspace index, never from `org-id-locations`.

## 9. Semantics

- **Keyword state**: each keyword is "active" or "done" according to its sequence (the `|`
  separator). An entry without keyword is not a task.
- **Tag inheritance**: an entry has its own tags plus those of its ancestors and the file
  tags, unless a tag is excluded from inheritance by the settings. The demo file sets tags on
  structural headings (`:procédure:`, `:important:`).
- **Category**: nearest `:CATEGORY:` property up the tree, the file-level drawer included,
  else the last `#+CATEGORY:` of the file, else the file name without its last extension
  (oracle `agenda/category-*.org`). The demo file defines categories at three levels, with
  `/`, `-` and `_` in values.
- **Priority value**: 1000 × (lowest − priority); an entry without cookie has the default
  priority. The range is not checked.
- **Property inheritance**: off unless configured per property.
- **Scheduled, deadline, closed**: from the planning line. Plain active timestamps in the
  title or body are calendar occurrences of the entry too.
- **Repeaters**: an occurrence series; see `FIDELITY.md` F02 for the effect of completing one.
  A month or year step that lands on a missing day overflows into the next month, as in
  Emacs (31 January `+1m` gives 2 March; oracle `agenda/calendar-edges.org`). In the agenda,
  a scheduled or deadline repeater shows its base date, today's reminder and future
  repeats, not past repeats; a plain timestamp shows every repeat.
- **Agenda rules** are the oracle's (`oracle/cases/agenda/*.agenda`; the engine reproduces
  every item line but those of diary expressions outside the closed list above, which
  orgami lists as not evaluated): reminders appear on today only; done entries are never reminded
  but stay on their own date unless the skip setting is on; a delay cookie on `SCHEDULED`
  hides the item until the delay has passed; date ranges are listed on each of their days;
  the `ARCHIVE` tag and `COMMENT` hide the subtree. A timestamp inside a source, example or
  comment block, a comment, verbatim or a link is not an occurrence; a range
  `<date>--<date>` is one everywhere except in comment lines and source blocks, and one,
  two or three dashes make it.
  - **Order**: time of day, entries without a time last; then urgency, highest first; then
    the order found: deadlines, log records, scheduled dates, ranges, timestamps. Urgency
    is the priority value, plus 99 and the days waited for a scheduled date; on today, less
    the days left for a deadline.
  - **Time**: the first time in the timestamp, else in the title (`9:30`, `9am`,
    `12pm-1pm`). Reminders and the middle days of a range have none. Hours of 24 and more
    are kept; a planned date or a range then belongs to the next day, while a plain
    timestamp stays on its written day.
  - **Impossible dates**: planned dates overflow (30 February is 1 March); a plain timestamp
    is not listed on its base date.
  - **Warning period**: a setting of 0 or less replaces every cookie, by its absolute value.
  - **Repeaters**: `+`, `++` and `.+` list the same days. Steps count from the first date
    (31 January `+1m`: 2 March, 31 March). Hour repeaters ignore minutes and daylight saving
    and list a day once. A plain timestamp repeats only if nothing follows its repeater, so
    `.+2d/4d` does not repeat there. Ranges never repeat. A zero repeater (`+0d`) does not
    repeat.
  - **Letter case**: planning keywords and priority cookies in lower case do not count in
    the agenda (oracle `agenda/letter-case.org`).
  - **Log mode**: `CLOSED: [`, `CLOCK: [` and `- State "KEYWORD"` with a keyword of the
    file, anywhere in the entry except comment lines and source blocks.
  - Not compared with Emacs: the order between files (the oracle runs one file at a time;
    the engine keeps the order it is given), the length of a range whose two ends carry
    different times, habits (`org-habit` is not loaded).
- **Archived, commented**: the `ARCHIVE` tag and the `COMMENT` keyword hide an entry from
  lists by default. The file tag `ARCHIVE` hides the whole file from the agenda, but its
  entries are not archived.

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
fragments and environments, export settings, macros, citations, radio targets, column view
definitions, table formulas, affiliated keywords (`#+name:`, `#+caption:`: separate keyword
lines here, part of the next element in Emacs), `%%(` diary lines, table.el tables,
subscripts and superscripts, inline code and calls, export snippets.

## 11. Open points

| Id | Question | Resolved by |
|---|---|---|
| V-01 | Priority cookie not directly after the keyword | Resolved (M1-T12): §2 |
| V-02 | Agenda treatment of planning-shaped lines in the body | Resolved (M2 oracle): §3 |
| V-03 | Exact tag character class in the pinned Org version | Resolved (M1-T12): §2 |
| V-04 | Fuzzy link resolution order | Resolved (M8-T05, oracle `links/fuzzy/order.org`): target, then name, then headline title, never body text: §8 |
| V-05 | Effect of `#+TODO:` lines placed after the first headline | Resolved (M2 oracle): §7 |
| V-06 | Whether a drawer may contain a headline-like line (it cannot: headlines win) and how Emacs displays the remainder | Resolved (M1-T12): §5 |
| V-07 | Case folding | Resolved (M1-T12, DEC-038): §2, §3, §9. Org's own readers disagree on lower-case planning words (`oracle/README.md`, Letter case); orgami's tree keeps the kind and marks the spelling |
| V-09 | Inline objects | Resolved (M1-T12): compared with the `object` lines of the oracle (546 lines); the remaining differences are named in `OracleInlineTest`, which fails if one disappears |
| V-08 | A file whose only line ends are lone carriage returns: Emacs reads each as a line end, orgami sees one line | Resolved (M3-T02): such a file is read-only |
