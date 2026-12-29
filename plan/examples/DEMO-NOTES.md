# DEMO-NOTES — What `demo.org` contains

`demo.org` is the demonstration file supplied by the owner, anonymised. It shows what the
software must read, display and edit without loss. Its keywords, tags and property names
are one user's; orgami handles them through `preferences.toml` alone (DEC-026). The figures below were computed from the
file; M1 and M2 tests assert them.

## 1. Anonymisation

- Client, party, person and place names replaced by invented ones; sector-specific wording
  made generic; addresses, e-mail addresses, telephone numbers, case numbers, access codes
  and URLs replaced by placeholders.
- Every UUID (entry IDs, case and instance identifiers, ID links) regenerated; letter case
  preserved (lower or upper).
- Every date shifted by the same number of whole weeks, in timestamps, in prose and in
  linked file names, so that day names remain correct. One implausible date
  (`<1970-01-15 Thu>`) was left as found on purpose.
- Nothing else changed: line count, heading levels, keywords, tags, property keys, drawer
  layout, blank lines, trailing whitespace and the final newline are those of the original.

The file must be treated as a fixture. It is not a description of real matters.

## 2. Figures

| Item | Count |
|---|---|
| Lines | 1,535 (each ends with a newline) |
| Headings | 269 (level 1: 8, level 2: 27, level 3: 57, level 4: 163, level 5: 14) |
| Headings without keyword (structure) | 70 |
| `DONE` | 164 |
| `FACTURER` | 17 |
| `CANCELLED` | 6 |
| `EVENT` | 6 |
| `IMPERATIF` | 3 |
| `TODO`, `ONGOING`, `AWAITING` | 1 each |
| Planning lines in legal position | 196 |
| `CLOSED` / `SCHEDULED` / `DEADLINE` pairs on them | 182 / 106 / 33 |
| Planning-shaped line inside a body | 1 (line 419) |
| Property drawers in legal position | 269, one per heading |
| `:PROPERTIES:` drawer in a body | 1 (contains `:DURATION: 60`) |
| `:ID:` properties | 269, of which 18 upper-case |
| `:CATEGORY:` properties | 27 |
| `LOGBOOK` drawers | 3 |
| `CLOCK` lines | 1 |
| Timestamps with a time range | 31 |
| Timestamps with a start time only | 4 |
| Links in double brackets | 6 (plus one plain URL, line 1287) |
| Blocks | 1 (`#+begin_quote`) |
| List items | 5 (2 in a body, 3 logbook records) |

Planning pair orders found: `CLOSED` alone (80), `CLOSED SCHEDULED` (73),
`CLOSED DEADLINE SCHEDULED` (17), `CLOSED DEADLINE` (6), `CLOSED SCHEDULED DEADLINE` (6),
`SCHEDULED` alone (10), `DEADLINE` alone (4).

Tags on headlines: `procédure` 27, `audience` 23, `PE` 22, `visio` 16, `PT` 12, `client` 9,
`courrier` 7, `rdv` 5, `délai` 5, `important` 5, `écritures` 4, `recherches` 1, `conseil` 1.

Priority cookies: `[#A]` five times and `[#B]` once directly after the keyword; one `[#A]`
after a title word (line 516).

Typed properties: `BILL_TIME` on 44 entries (sum 145.5; sum over `FACTURER` entries 65.0),
`PELIKAN_BILLING_LABEL` and `PELIKAN_BILLING_DESCRIPTION` on 29 entries each,
`PELIKAN_CASE_ID` on 16 headings, `PELIKAN_INSTANCE_ID` on 7.

## 3. Constructs the software must handle

| Construct | Where | Why it matters |
|---|---|---|
| File keywords `#+title`, `#+CATEGORY`, `#+STARTUP: show2levels` | lines 1–3 | File settings, initial folding |
| Five heading levels, structure headings without keyword | throughout | Outline; entries that are not tasks |
| Custom keywords, active and done | throughout | Settings-driven keyword recognition |
| Keyword-like word as title text, then a priority cookie | line 516 | Only the first word can be the keyword; open point V-01 |
| Tags with accents and upper-case tags | throughout | Tag character class; open point V-03 |
| Tags on structure headings | lines 536, 1401 | Tag inheritance |
| Statistics cookie `[6/6]` in a title | line 1058 | Updated when children change state (F17) |
| Trailing space at the end of a headline and of a body line | lines 1394, 936 | Byte preservation |
| Planning pairs in several orders | throughout | Order preserved; insertion rules verified by oracle |
| Done entries without `CLOSED` (5) | for instance line 610 | Valid; displayed as found |
| `CLOSED` earlier than `SCHEDULED` (2) | for instance line 1459 | Valid; no "correction" |
| `DEADLINE` with a time range | line 694 | Timestamp grammar on deadlines |
| Day names in French (`Lun`, `Mar`, `Ven`) | six timestamps | Tolerant reading; never rewritten unless edited |
| Date in 1970 | line 159 | No plausibility filtering |
| Open entries in the future | eight planning lines in 2027 | Calendar and upcoming lists |
| `:ID:` on every heading, two letter cases | throughout | Entry references; no case normalisation |
| `:CATEGORY:` at several levels, with `/`, `-`, `_` | throughout | Category resolution |
| User-defined properties, decimal value `0.5` | throughout | Typed properties and reports, by configuration only |
| `LOGBOOK` with a clock line and a note continued after `\\` | lines 337–341 | Logbook record parsing |
| `LOGBOOK` with rescheduling records | lines 631–633, 1063–1065 | Format reproduced by F05 |
| Planning-shaped line and a `:PROPERTIES:` drawer inside a body | lines 418–423 | Not planning, not entry properties; open point V-02 |
| Body text under a structure heading, before its children | for instance lines 391, 1400 | Belongs to the parent; insertion happens after it |
| Quote block | lines 360–370 | Block element; content untouched |
| Plain list with a URL | lines 1287–1288 | List items, plain links |
| Links: `id:`, `file:` with search option, bare internal, `https:` | lines 407, 650, 772, 936, 979, 1424 | Link forms and resolution |
| Typographic apostrophes and accented text | throughout | UTF-8 handling |
| Irregular blank lines between entries | throughout | Blank lines belong to the text and are kept |

## 4. Use in tests

- M1: round-trip, tiling, and the figures of §2.
- M2: keyword classification, inheritance, category of each entry, agenda on chosen weeks,
  report totals of §2, diagnostics (line 419, French day names).
- M4 onwards: operations are exercised on temporary copies; `demo.org` itself is never
  modified.
