# Synthetic fixtures

Small Org files written for the tests.

- Synthetic only: invented, generic text. Never real data, not even shortened or anonymised.
- One construct per file, a few lines long.
- The file is named after the construct, in lower case with hyphens: `no-final-newline.org`.
- Use Org's default keywords (`TODO`, `DONE`) unless the construct is about keywords.
- The bytes are the fixture. Do not open these files with a tool that normalises white space,
  line endings, the final newline or the byte order mark. Write unusual bytes with `printf`, with
  octal escapes, and check them with `xxd`.

| File | Construct |
|---|---|
| `blocks.org` | blocks with elements, with raw text and with verse, a block without an end |
| `byte-order-mark.org` | starts with a UTF-8 byte order mark |
| `comments-fixed-width-rules.org` | comments, fixed-width lines, horizontal rules, and lines almost like them |
| `crlf-line-endings.org` | every line ends with `\r\n` |
| `diagnostics.org` | one line at least for each diagnostic; its preferences are in `diagnostics.toml` |
| `footnote-definitions.org` | footnote definitions and what ends them |
| `headline-inside-block-and-drawer.org` | headline-like lines between `#+begin_` and `#+end_`, and in a drawer |
| `keyword-lines.org` | settings of the file, before and after a headline |
| `lists.org` | nested lists, checkboxes, terms, counters, and what ends a list |
| `mixed-line-endings.org` | lines ending with `\r\n` and with `\n`, and a `\r` inside a line |
| `no-final-newline.org` | the last line has no newline |
| `planning-line-in-body.org` | lines shaped like a planning line that are not directly after a headline |
| `reading-log.org` | typed properties to add up, some of them invalid; its preferences are in `reading-log.toml` |
| `tables.org` | rows, a rule, a formula |
| `timestamp-forms.org` | the forms of timestamps, on planning lines |

Tests read them from the class path: `/synthetic/no-final-newline.org`.
