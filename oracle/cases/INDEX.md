# Cases of the operations family

One row per case directory; `./og check` fails when a directory and this table disagree. How a case
is written and what the names of the gestures mean is in `../README.md`.

| Case | Operation | What it settles |
|---|---|---|
| `keyword-everywhere-rename` | F01 | A keyword with another name on every entry that has it, tags aligned, and where it is declared: no log, no other date. |
| `todo-adapt-indentation` | F01 | format.adapt_indentation = true indents the new planning line and the drawer. |
| `todo-add-keyword` | F01 | Adding a keyword to an entry without one, tags realigned. |
| `todo-add-keyword-spaces` | F01 | Several spaces after the stars are reduced to one when a keyword is added. |
| `todo-blocked-by-checkbox` | F01 | todo.enforce_checkbox_dependencies: a box of the entry is open. |
| `todo-blocked-by-child` | F01 | todo.enforce_dependencies: a child is open, nothing is written. |
| `todo-blocked-by-earlier` | F01 | todo.enforce_dependencies: the parent has ORDERED and an earlier sibling is open. |
| `todo-blocked-children-done` | F01 | todo.enforce_dependencies: every child is done, so the entry can be. |
| `todo-blocked-noblocking` | F01 | todo.enforce_dependencies: NOBLOCKING lets the entry be done. |
| `todo-blocked-open-state` | F01 | todo.enforce_dependencies: no keyword at all is no state that has to wait. |
| `todo-blocked-reopen` | F01 | todo.enforce_dependencies: a done entry can be opened again although a child is open. |
| `todo-commented` | F01 | A COMMENT entry: the keyword changes, COMMENT stays, and the tags are aligned as if COMMENT were absent. |
| `todo-done-again` | F01 | Setting the state the entry already has: CLOSED is not renewed. |
| `todo-done-log-none` | F01 | Without logging, entering a done state writes the keyword only. |
| `todo-done-log-note` | F01 | log.done = note: CLOSED, and a record CLOSING NOTE. |
| `todo-done-log-note-cancelled` | F01 | log.done = note, note cancelled: CLOSED stays. |
| `todo-done-log-note-with-mark` | F01 | log.done = note and a mark ! on DONE: the mark wins, the record is a State one and no note is asked. |
| `todo-done-log-time` | F01 | Finishing a task with log.done = time: CLOSED, tags of the headline realigned. |
| `todo-done-planning-indented` | F01 | An indented planning line keeps its indentation and extra spaces; CLOSED goes after the indentation; trailing white space goes. |
| `todo-done-planning-order` | F01 | CLOSED goes before the items already on the planning line, whose order is kept. |
| `todo-done-replaces-closed` | F01 | Entering a done state from an entry that still has CLOSED: the old item is replaced and the new one is first. |
| `todo-done-then-reopen` | F01 | Two commands: done, then TODO again. The spaces after the keyword and before the tags do not come back. |
| `todo-done-to-done-adds-no-closed` | F01 | From one done state without CLOSED to another: none is added. |
| `todo-done-to-other-done` | F01 | From one done state to another: CLOSED stays as it was. |
| `todo-from-none-to-done` | F01 | From no keyword straight to a done state: CLOSED is written. |
| `todo-hostile-blank-before-planning` | F01 | A planning-shaped line after a blank line is body text. |
| `todo-hostile-body-planning` | F01 | A planning-shaped line in the body is not the planning line: a new line is created. |
| `todo-hostile-byte-order-mark` | F01 | A byte order mark is kept. |
| `todo-hostile-crlf` | F01 | CRLF line endings: new lines get them too. |
| `todo-hostile-headline-in-block` | F01 | A headline-like line inside a block ends the entry, as anywhere. |
| `todo-hostile-logbook-after-text` | F01 | A LOGBOOK further down in the body is the logbook. |
| `todo-hostile-logbook-in-block` | F01 | A LOGBOOK inside a block: Emacs does not take it for the logbook, but writes the new drawer inside the block, under that line. |
| `todo-hostile-logbook-of-child` | F01 | The LOGBOOK of a child is not that of the entry. |
| `todo-hostile-logbook-unclosed` | F01 | A :LOGBOOK: line without :END: is text, yet the new drawer goes under it instead of above. |
| `todo-hostile-no-final-newline` | F01 | The headline is the last line and has no newline: saving adds one. |
| `todo-hostile-no-final-newline-body` | F01 | The body has no final newline. |
| `todo-hostile-planning-text` | F01 | Free text on the planning line: kept when CLOSED is added. |
| `todo-hostile-planning-text-reopen` | F01 | Free text after CLOSED is removed with it, up to the next item. |
| `todo-hostile-reopen-body-closed` | F01 | Leaving a done state does not touch a CLOSED in the body. |
| `todo-hostile-tab-after-keyword` | F01 | A tab after the keyword: the word is title text, so the new keyword is inserted before it. |
| `todo-local-keywords` | F01 | A #+TODO: line replaces the keywords of the preferences: a word they know is title text. |
| `todo-log-existing-logbook` | F01 | The record goes to the top of an existing logbook. |
| `todo-log-into-drawer-property` | F01 | An inherited property LOG_INTO_DRAWER overrides log.into_drawer. |
| `todo-log-other-drawer` | F01 | log.into_drawer names another drawer; the LOGBOOK of the entry is left alone. |
| `todo-logging-property` | F01 | A property LOGGING replaces log.done and the marks for the entry: here nil. |
| `todo-mark-blank-line-follows` | F01 | A blank line follows the headline: a drawer goes before it, a record without drawer after it. |
| `todo-mark-blank-lines-then-headline` | F01 | Only blank lines before the next headline: without drawer the record goes after them, with a drawer before. |
| `todo-mark-body-indented-list` | F01 | Without drawer, an indented list at the start of the body: the record is not indented. |
| `todo-mark-body-starts-with-list` | F01 | Without drawer, the record goes directly above a list that starts the body, and so becomes its first item. |
| `todo-mark-both` | F01 | Leaving WAIT (time) for DROP (note): the mark of the new state decides, one record. |
| `todo-mark-done-and-closed` | F01 | A done state with a mark, and log.done = time: CLOSED and a record. |
| `todo-mark-from-preferences` | F01 | Marks given by the preferences (log_enter, log_leave) act as those of a #+TODO: line. |
| `todo-mark-leave` | F01 | Mark after the slash: leaving WAIT for a state without mark is recorded. |
| `todo-mark-leave-to-none` | F01 | Leaving WAIT for no keyword at all writes no record. |
| `todo-mark-next-entry-follows` | F01 | The next headline follows directly: drawer or record goes between. |
| `todo-mark-note` | F01 | A mark @ asks for a note: first line ends with two backslashes, text indented by two. |
| `todo-mark-note-cancelled` | F01 | Cancelling the note (C-c C-k): the state changes and no record is written. |
| `todo-mark-note-empty` | F01 | A note left empty: the record is written without backslashes. |
| `todo-mark-note-lines` | F01 | A note of several lines, one of them blank, one indented. |
| `todo-mark-time` | F01 | A mark ! on entering: record State "NEW" from "OLD", padding to 12 columns; in the drawer or in the body. |
| `todo-mark-time-from-none` | F01 | Record when the entry had no keyword: from is followed by blanks only. |
| `todo-mark-time-long-keyword` | F01 | Padding when the keywords with their quotes are longer than 12 characters. |
| `todo-marks-twice` | F01 | Two recorded changes: the second record goes above the first in the drawer, and in the body. |
| `todo-marks-twice-oldest-first` | F01 | As todo-marks-twice with states_order_reversed = false. |
| `todo-remove-keyword-from-active` | F01 | Removing the keyword of an active entry. |
| `todo-remove-keyword-from-done` | F01 | Removing the keyword of a done entry removes CLOSED too. |
| `todo-reopen-closed-last` | F01 | Leaving a done state with CLOSED last: no trailing space is left. |
| `todo-reopen-keeps-others` | F01 | Leaving a done state with other items on the planning line, CLOSED being in the middle. |
| `todo-reopen-log-none` | F01 | Leaving a done state when nothing is logged (log.done none, no marks): CLOSED stays. |
| `todo-reopen-log-none-with-marks` | F01 | As todo-reopen-log-none, but some keyword of the file has a logging mark: CLOSED is removed. |
| `todo-reopen-log-time` | F01 | Leaving a done state removes CLOSED, and the planning line when nothing else is on it. |
| `todo-replace-keyword-spaces` | F01 | Spaces after the keyword are reduced to one; those inside and after the title stay. |
| `todo-several-sequences` | F01 | With several sequences in the file, any of their keywords may be set. |
| `todo-startup-logdone` | F01 | #+STARTUP: logdone turns log.done on. |
| `todo-startup-nologdone` | F01 | #+STARTUP: nologdone turns log.done off. |
| `todo-trailing-space-with-tags` | F01 | White space after the tags stays when the state changes, and the spaces before them are realigned. |
| `todo-unknown-state` | F01 | A state that the file does not know is refused and nothing is written. |
| `todo-done-lower-case-planning` | F01 | org-todo compares case: it does not see scheduled: as a planning line and puts CLOSED on a line of its own above, which makes the old line body text. |
| `todo-reopen-lower-case-closed` | F01 | org-todo does not remove a lower-case closed:. |
| `todo-done-indented-deep` | F01 | format.adapt_indentation = true under a title of level 9: a new line at column 10. |
| `repeat-body-only` | F02 | No planning line, a repeater in the body: the entry repeats. |
| `repeat-body-timestamps` | F02 | Timestamps of the body: active ones with a repeater move too, inactive ones, those in blocks and those of children do not. |
| `repeat-cancel-repeater` | F02 | org-todo with prefix argument -1: the repeater becomes +0 and the entry is closed for good. |
| `repeat-crlf` | F02 | A CRLF file. |
| `repeat-deadline-only-repeats` | F02 | A SCHEDULED item without repeater is removed when the deadline repeats. |
| `repeat-dot-plus-day` | F02 | .+3d: three days from today; the time of day stays. |
| `repeat-dot-plus-future` | F02 | .+1w with a date to come: a week from today, which may be earlier than the old date. |
| `repeat-double-plus-future` | F02 | ++1w with a date to come: one step all the same. |
| `repeat-double-plus-today` | F02 | ++1w on the day itself, with a time still to come: one step. |
| `repeat-double-plus-week` | F02 | ++1w: steps until the date is after today; the weekday is kept. |
| `repeat-existing-drawers` | F02 | Existing LAST_REPEAT, properties and logbook, tags and a parent cookie. |
| `repeat-first-delay-only` | F02 | A delay --2d applies to the first occurrence: it is removed; -2d stays. |
| `repeat-from-no-keyword` | F02 | An entry without keyword, set to DONE: it ends without keyword. |
| `repeat-habit` | F02 | A repeater .+2d/4d. |
| `repeat-hour` | F02 | +2h. |
| `repeat-hour-dot-plus` | F02 | .+2h: two hours from now, to the minute. |
| `repeat-hour-double-plus` | F02 | ++5h: steps until the time is after now. |
| `repeat-hour-without-time` | F02 | +2h without time of day: Emacs stops half way: the entry is reset, LAST_REPEAT and the record are written, and the date does not move. |
| `repeat-log-done-note` | F02 | log.done = note and log.repeat = time: the record is a CLOSING NOTE, not a State one. |
| `repeat-log-repeat-none` | F02 | log.repeat = none: no record and no LAST_REPEAT. |
| `repeat-log-repeat-none-clock` | F02 | log.repeat = none, but the entry has a clock line: LAST_REPEAT is written. |
| `repeat-log-repeat-note` | F02 | log.repeat = note: the State record has a text. |
| `repeat-many-steps` | F02 | More than ten steps of ++1d: Emacs asks whether to go on; answered yes. |
| `repeat-many-steps-refused` | F02 | The same, answered no: the entry is reset and recorded, and its date has moved by nine steps. |
| `repeat-mark-on-todo` | F02 | A mark ! on TODO: the way back to TODO writes no record of its own. |
| `repeat-month-end` | F02 | 31 January + 1 month is 2 March in a leap year. |
| `repeat-month-end-double-plus` | F02 | 31 January, ++1m, done on 5 April: the overflow of each step adds up. |
| `repeat-month-end-twice` | F02 | 31 January + 1 month, done twice: the second step starts from 2 March. LAST_REPEAT is replaced. |
| `repeat-no-final-newline` | F02 | The planning line is the last line and has no newline. |
| `repeat-other-done-state` | F02 | Any done state repeats, cancelling included. |
| `repeat-plus-week` | F02 | +1w: one step, even when the result is still past; state reset, LAST_REPEAT, a State record, no CLOSED. |
| `repeat-schedule-and-deadline` | F02 | Both items repeat, each by its own repeater; the warning cookie stays. |
| `repeat-schedule-only-repeats` | F02 | A DEADLINE without repeater stays when the schedule repeats. |
| `repeat-time-range` | F02 | A time range is kept. |
| `repeat-to-first-state` | F02 | Without REPEAT_TO_STATE, the first keyword of the sequence, not the one before. |
| `repeat-to-state-property` | F02 | REPEAT_TO_STATE names the state after completion. |
| `repeat-to-state-unknown` | F02 | REPEAT_TO_STATE that is no keyword of the file is ignored. |
| `repeat-type-keywords` | F02 | With a type sequence, the state before. |
| `repeat-year` | F02 | +1y from 29 February. |
| `repeat-zero` | F02 | +0d is no repeater: the entry is done and keeps CLOSED. |
| `repeat-lower-case-planning` | F02 | A repeater after scheduled: only works when log.done writes CLOSED above it, as under the sample preferences; under Org's defaults the entry stays done and the date does not move. |
| `repeat-headline-timestamp` | F02 | A repeater in the title: its timestamp moves too; the tags are placed before, not after. |
| `repeat-property-timestamp` | F02 | A timestamp with a repeater in the property drawer moves too. |
| `repeat-body-places` | F02 | Where a timestamp of the body moves: items, terms, tables, ranges, drawers, quotes and footnotes; not in verbatim text, links, comments and keyword lines. |
| `repeat-caption` | F02 | A timestamp with a repeater in a caption moves. |
| `repeat-zero-first` | F02 | The first repeater of the entry is +0w and another one is not: the entry does not repeat. |
| `repeat-zero-second` | F02 | A repeater of zero after another one: +0d stays, .+0d goes to today. |
| `repeat-parent-cookie-tags` | F02 | The cookie of the parent is right before and after: its tags are placed all the same. |
| `repeat-logging-property` | F02 | A LOGGING property with a mark on TODO: the only record is that of the way back. |
| `repeat-logging-property-off` | F02 | LOGGING: nil, no record and no LAST_REPEAT. |
| `repeat-mark-log-repeat-none` | F02 | A mark @ on DONE and log.repeat = none: the record of the mark is written. |
| `repeat-mark-log-repeat-note` | F02 | A mark ! on DONE and log.repeat = note: the record has a text. |
| `repeat-log-repeat-note-cancelled` | F02 | log.repeat = note, cancelled: all but the record. |
| `repeat-remove-body-scheduled` | F02 | The SCHEDULED item without repeater is removed when another timestamp repeats, and with it those of the body, blocks included. |
| `repeat-planning-line-removed` | F02 | A repeater in the body and a SCHEDULED item without: the planning line goes away. |
| `repeat-adapt-indentation` | F02 | Indented text: the new drawer and the record have the indentation of the planning line. |
| `repeat-adapt-indentation-body-only` | F02 | Indented text, no planning line, and log.done = time: no line remains of the CLOSED item. |
| `repeat-closed-before` | F02 | A CLOSED item of an entry that is open goes away. |
| `repeat-commented` | F02 | A commented entry. |
| `repeat-to-done-state` | F02 | REPEAT_TO_STATE is a done state: the entry stays done, without CLOSED, and its dates move. |
| `repeat-to-state-not-inherited` | F02 | REPEAT_TO_STATE of the parent, without inheritance. |
| `repeat-second-sequence` | F02 | Two sequences: back to the first keyword of the one of the old state. |
| `repeat-nine-steps` | F02 | Nine steps of ++1d are enough: no question. |
| `repeat-ten-steps` | F02 | Ten steps of ++1d are needed: Emacs asks before the tenth. |
| `repeat-cancel-places` | F02 | org-todo with prefix argument -1: every repeater of the entry becomes +0, in the title and in properties too. |
| `repeat-cancel-in-block` | F02 | org-todo with prefix argument -1: the repeater of a text in a block becomes +0 too. |
| `repeat-cookies-as-written` | F02 | A warning before the repeater, two spaces between them, no day name: the cookies stay as they are, the day name is written. |
| `repeat-hour-range` | F02 | Repeaters by the hour on a range of times: both ends move, but .+2h from another day loses the end. |
| `repeat-hour-range-near` | F02 | .+2h on a range near now: both ends move; an end whose minute would pass two hours, or go back more than one, is lost. |
| `repeat-long-cookies` | F02 | More than 16 characters after the time: Emacs resets the entry, then does not find the timestamp. |
| `repeat-blank-lines` | F02 | Blank lines after the planning line: the drawer goes before them, a record of the body after them. |
| `repeat-dot-plus-month` | F02 | .+1m from 31 January: the month after today overflows. |
| `repeat-last-repeat-lower-case` | F02 | An existing :last_repeat: is written again in capitals. |
| `repeat-log-repeat-none-clock-child` | F02 | log.repeat = none and a clock line in a child: no LAST_REPEAT. |
| `repeat-lone-block-line` | F02 | A date with a repeater in a line that opens a block which nothing closes. |
| `repeat-to-state-set` | F02 | todo.repeat_to_state names the state after completion. |
| `repeat-to-state-set-previous` | F02 | todo.repeat_to_state = previous: the state that the entry had. |
| `repeat-to-state-set-previous-no-keyword` | F02 | todo.repeat_to_state = previous, for an entry that had no keyword. |
| `repeat-to-state-set-unknown` | F02 | todo.repeat_to_state that is no keyword of the file is ignored. |
| `repeat-to-state-set-type` | F02 | todo.repeat_to_state wins over the old state of a set of types. |
| `repeat-to-state-set-property` | F02 | REPEAT_TO_STATE wins over todo.repeat_to_state. |
| `repeat-to-state-set-property-unknown` | F02 | REPEAT_TO_STATE that is no keyword of the file wins over todo.repeat_to_state too: the first state of the sequence. |
| `priority-add` | F03 | The cookie goes after the keyword; tags are realigned. |
| `priority-add-comment` | F03 | The cookie goes before COMMENT. |
| `priority-add-comment-tags` | F03 | The tags of a COMMENT entry are aligned with COMMENT in the line. |
| `priority-add-crlf` | F03 | A CRLF file. |
| `priority-add-empty-headline` | F03 | An entry with nothing after the stars. |
| `priority-add-empty-title` | F03 | An entry without title. |
| `priority-add-lower-case` | F03 | A lower-case [#a] is taken for the cookie and replaced. |
| `priority-add-no-keyword` | F03 | Without keyword, the cookie goes after the stars. |
| `priority-add-spaces` | F03 | Extra spaces before the title stay after the new cookie. |
| `priority-add-spaces-no-keyword` | F03 | Without keyword, extra spaces after the stars stay before the new cookie. |
| `priority-add-tab-no-keyword` | F03 | Without keyword, the cookie goes before a tab that follows the stars. |
| `priority-add-tags-only` | F03 | An entry with tags and no title. |
| `priority-add-trailing-space` | F03 | White space at the end of the headline stays. |
| `priority-add-undeclared-keyword` | F03 | After a word that is no keyword of the file, the cookie goes before that word. |
| `priority-change` | F03 | The letter only is replaced, spaces around the cookie included. |
| `priority-change-in-title` | F03 | A cookie at the end of the title is the priority and is changed there. |
| `priority-change-no-space` | F03 | A cookie not followed by a space. |
| `priority-change-same` | F03 | Setting the priority the entry already has still realigns the tags. |
| `priority-change-second-cookie` | F03 | With two cookies, the first is changed. |
| `priority-cycle-lower-case` | F03 | A lower-case cookie is outside any range: up and down remove it. |
| `priority-cycle-numbers` | F03 | Up and down with priorities that are numbers. |
| `priority-cycle-outside-range` | F03 | From a cookie outside the range, one step into it is written, any other removes the cookie. |
| `priority-default-out-of-range` | F03 | Up without cookie is refused when the default of the file is outside its range. |
| `priority-down-from-lowest` | F03 | org-priority-down on the lowest priority removes the cookie; again, it gives the highest. |
| `priority-down-from-none` | F03 | org-priority-down on an entry without cookie gives the default priority, then the next one down. |
| `priority-number` | F03 | Priorities that are numbers. |
| `priority-out-of-range` | F03 | A letter outside the range is refused. |
| `priority-range-in-file` | F03 | A #+PRIORITIES: line extends the range. |
| `priority-range-in-preferences` | F03 | The range of the preferences. |
| `priority-remove` | F03 | Removing takes the cookie and one space. |
| `priority-remove-absent` | F03 | Removing a cookie that is not there is an error and writes nothing. |
| `priority-remove-at-end` | F03 | Removing a cookie at the end of the title leaves the space before it. |
| `priority-remove-in-title` | F03 | Removing a cookie in the middle of the title. |
| `priority-remove-only-cookie` | F03 | Removing the cookie of an entry whose title is empty. |
| `priority-remove-spaces` | F03 | Removing leaves the other spaces. |
| `priority-set-after-title-word` | F03 | V-01: a cookie that is not directly after the keyword is the one changed. |
| `priority-up-from-highest` | F03 | org-priority-up on the highest priority removes the cookie; again, it gives the lowest. |
| `priority-up-from-none` | F03 | org-priority-up on an entry without cookie gives the default priority, then the next one up. |
| `tags-accents` | F04 | Accented and upper-case tags; the width counts characters. |
| `tags-add` | F04 | The user types the whole list of tags at the prompt. |
| `tags-add-commented` | F04 | The tags of a COMMENT entry are aligned with COMMENT in the line. |
| `tags-add-empty-headline` | F04 | Tags on an entry with nothing after the stars. |
| `tags-add-keeps-order` | F04 | The order typed is the order written, not an alphabetical one. |
| `tags-add-keyword-only` | F04 | Tags on an entry with a keyword and no title. |
| `tags-add-priority-only` | F04 | Tags on an entry with a keyword, a priority and no title. |
| `tags-add-trailing-space` | F04 | White space at the end of the headline goes when the first tag is set. |
| `tags-change-trailing-space` | F04 | White space after the tags goes when they change. |
| `tags-column-20` | F04 | Positive column: the tags start at column 20, counted from 0. |
| `tags-column-20-long` | F04 | Positive column, title longer than the column: one space. |
| `tags-column-default-long` | F04 | Column -77 and a title that leaves no room: one space. |
| `tags-column-minus-20` | F04 | Negative column: the tags end at column 20. |
| `tags-column-minus-20-exact` | F04 | Negative column, just enough room: one space. |
| `tags-column-minus-20-one-short` | F04 | Negative column, one character too many: one space, the tags end after the column. |
| `tags-crlf` | F04 | A CRLF file. |
| `tags-duplicate` | F04 | A tag typed twice is written twice. |
| `tags-empty-tag-in-group` | F04 | A group with an empty tag is a tag group; it is replaced. |
| `tags-fast-exclusive-group` | F04 | Fast selection: a tag of a `{ }` group takes the other one off. |
| `tags-fast-group-of-a-tag` | F04 | Fast selection: the tags of a `[ ]` group stay together. |
| `tags-glued` | F04 | A group glued to the title is title text. |
| `tags-inherited` | F04 | Tags of the ancestors and of the file are not written on the entry. |
| `tags-invalid-characters` | F04 | Characters that a tag cannot hold become separators. |
| `tags-not-a-tag-group` | F04 | A group with an invalid character is title text and stays. |
| `tags-remove` | F04 | Removing all tags takes the spaces before them. |
| `tags-remove-from-empty-title` | F04 | Removing the tags of an entry without title leaves one space after the stars. |
| `tags-remove-from-keyword-only` | F04 | Removing the tags of an entry with a keyword and no title. |
| `tags-remove-trailing-space` | F04 | Removing all tags takes the white space after them too. |
| `tags-same-trailing-space` | F04 | Setting the same tags realigns them and keeps the white space after them. |
| `tags-tab-before` | F04 | A tab before the tags is replaced by spaces. |
| `tags-width-combining` | F04 | A combining mark takes no column (UTF-8 locale). |
| `tags-width-emoji` | F04 | An emoji takes two columns. |
| `tags-width-emoji-sequence` | F04 | A sequence joined by ZWJ, and a variation selector. |
| `tags-width-emphasis` | F04 | Emphasis markers, entities and sub-scripts count as written. |
| `tags-width-link` | F04 | A link in the title: the alignment counts the description that is displayed, not the text of the link. |
| `tags-width-right-to-left` | F04 | Hebrew letters take one column each. |
| `tags-width-tab-in-title` | F04 | A tab in the title reaches the next multiple of eight. |
| `tags-width-typographic` | F04 | Typographic characters: apostrophe, dash, ellipsis, euro, no-break space. |
| `tags-width-wide` | F04 | A CJK character takes two columns, in the title and in the tags. |
| `tags-width-keycap` | F04 | A key is a digit, a selector and a combining key: one column, unlike other emoji. |
| `tags-width-keycap-bare` | F04 | The same without the selector. |
| `tags-width-text-selector` | F04 | A heart with the selector of the text form takes two columns. |
| `tags-width-skin-tone` | F04 | A skin tone after a sign that has none is an emoji of its own. |
| `tags-everywhere-remove` | F04 | `org-set-tags` without the tag on every entry that has it. |
| `tags-everywhere-merge` | F04 | The new name is a tag already: an entry that has both keeps it once. |
| `tags-everywhere-rename` | F04 | `org-set-tags` with another name on every entry that has the tag: inherited tags are not written, other lines stay as they are. |
| `schedule-adapt-indentation` | F05 | Date given: format.adapt_indentation = true: the new line is indented. |
| `schedule-add` | F05 | Date given: a planning line is created under the headline. |
| `schedule-add-indented-line` | F05 | Date given: an indented planning line keeps its indentation. |
| `schedule-add-next-to-others` | F05 | Date given: the new item goes first, before the one that is there. |
| `schedule-add-range` | F05 | Date given: a time range is written when given. |
| `schedule-add-time` | F05 | Date given: a time of day is written when given. |
| `schedule-add-timestamp` | F05 | Date given: a full timestamp with repeater: both are written. |
| `schedule-add-to-closed` | F05 | Date given: CLOSED is removed when a date is set, even on a done entry. |
| `schedule-add-to-closed-only` | F05 | Date given: CLOSED alone on the line is replaced. |
| `schedule-add-wrong-day-name` | F05 | Date given: the day name is computed, not copied. |
| `schedule-change-date-only` | F05 | Date given: the old time of day goes when the new date has none; so does a range. |
| `schedule-change-double-spaces` | F05 | Date given: spaces and text around the item that changes. |
| `schedule-change-first-delay` | F05 | Date given: a delay of the form --2d after a repeater is lost. |
| `schedule-change-french-day` | F05 | Date given: a day name in another language is replaced by the English one; the record copies the old text. |
| `schedule-change-habit-repeater` | F05 | Date given: a repeater of the form .+2d/4d is kept. |
| `schedule-change-keeps-repeater` | F05 | Date given: a repeater of the old timestamp is kept when the new one has none. |
| `schedule-change-moves-first` | F05 | Date given: the item that changes is taken out and written first: the order of the line changes. |
| `schedule-change-repeater` | F05 | Date given: a repeater in the new timestamp replaces the old cookies. |
| `schedule-change-text-between` | F05 | Date given: text between the item that changes and the next one goes with it. |
| `schedule-hostile-body-planning` | F05 | Date given: a planning-shaped line in the body does not count as the old date, and stays. |
| `schedule-hostile-crlf` | F05 | Date given: a CRLF file. |
| `schedule-hostile-no-final-newline` | F05 | Date given: the planning line has no final newline. |
| `schedule-hostile-planning-under-drawer` | F05 | Date given: a planning line under the property drawer is body text. |
| `schedule-hostile-property-drawer-first` | F05 | Date given: a property drawer directly after the headline: the planning line goes above it. |
| `schedule-hostile-two-items` | F05 | Date given: two SCHEDULED items on the line: the first is replaced, but the record gives the date of the last. |
| `schedule-log-existing-logbook` | F05 | Date given: the record goes to the top of the logbook, after the property drawer; the old time is in the record. |
| `schedule-log-new-logbook-place` | F05 | Date given: a new logbook goes after the property drawer, before a drawer of the body. |
| `schedule-log-none` | F05 | Date given: without logging. |
| `schedule-log-note` | F05 | Date given: log = note: a record with its text. |
| `schedule-remove` | F05 | Removal: the planning line goes when it becomes empty; with its record. |
| `schedule-remove-absent` | F05 | Removal: nothing to remove: nothing is written. |
| `schedule-remove-body` | F05 | Removal: items of the same kind in the body are removed too, even in a block, with their line when nothing is left on it; in the middle of a line both spaces go and two words are joined. |
| `schedule-remove-keeps-others` | F05 | Removal: the other item stays. |
| `schedule-remove-log-none` | F05 | Removal: without logging. |
| `schedule-remove-log-note` | F05 | Removal: with a note. |
| `schedule-remove-spaces` | F05 | Removal: spaces around the item that is removed. |
| `schedule-same-date` | F05 | Date given: the date it already has: no record. |
| `schedule-same-date-log` | F05 | Date given: the date it already has, but with a time that goes: a record. |
| `schedule-same-date-repeater` | F05 | Date given: the date it already has, with a repeater: Emacs writes a record although nothing changed. |
| `schedule-startup-logreschedule` | F05 | Date given: #+STARTUP: logreschedule. |
| `schedule-twice` | F05 | Date given twice: the second record goes above the first. |
| `schedule-typed-duration` | F05 | Prompt: a range typed as 23:00+2, which passes midnight, gives 25:00. |
| `schedule-typed-future-day` | F05 | Prompt: a month and a day that are past: those of next year. |
| `schedule-typed-past-day` | F05 | Prompt: the same with `dates.prefer_future = false`: those of this year. |
| `schedule-typed-keeps-range` | F05 | Prompt: the same with a time range. |
| `schedule-typed-keeps-time` | F05 | Prompt: the prompt proposes the old time, and a day chosen in the calendar keeps it. |
| `schedule-typed-range` | F05 | Prompt: a range typed as 9:00-10:30. |
| `schedule-typed-time-only` | F05 | Prompt: a time alone keeps the old day. |
| `schedule-typed-unchanged` | F05 | Prompt: the proposed value accepted as it is. |
| `schedule-lower-case-change` | F05 | An item written scheduled: is changed like SCHEDULED:, and written back in capitals; the record quotes the old date. |
| `schedule-lower-case-remove` | F05 | An item written scheduled: is removed, and the line with it. |
| `schedule-lower-case-remove-next-to-others` | F05 | Removing a lower-case item leaves the lower-case item of the other kind as it is. |
| `schedule-lower-case-other-item` | F05 | Adding SCHEDULED before a lower-case deadline:, which keeps its spelling: the line is recognised as a planning line. |
| `schedule-lower-case-repeater` | F05 | The repeater of a lower-case item is kept. |
| `schedule-lower-case-in-body` | F05 | A lower-case item in the body is not the planning line and stays; nothing is recorded. |
| `schedule-lower-case-remove-body` | F05 | Removing the date also deletes the items of the body, in either case, and joins the words around them. |
| `schedule-mixed-case-change` | F05 | Scheduled: with one capital is read and replaced too. |
| `schedule-lower-case-closed` | F05 | Setting a date removes a lower-case closed:. |
| `schedule-change-keeps-delay` | F05 | Date given: a delay without repeater is kept. |
| `schedule-change-both-cookies` | F05 | Date given: a repeater and a delay in the new timestamp are both written, and the old cookies go. |
| `schedule-change-catch-up` | F05 | Date given: a repeater from the future on, and a delay in weeks, replace the old cookies. |
| `schedule-give-cumulate-hour` | F05 | Date given: a repeater + and a delay, both in hours. |
| `schedule-give-cumulate-day` | F05 | Date given: a repeater + and a delay, both in days. |
| `schedule-give-cumulate-week` | F05 | Date given: a repeater + and a delay, both in weeks. |
| `schedule-give-cumulate-month` | F05 | Date given: a repeater + and a delay, both in months. |
| `schedule-give-cumulate-year` | F05 | Date given: a repeater + and a delay, both in years. |
| `schedule-give-catch-up-hour` | F05 | Date given: a repeater ++ and a delay, both in hours. |
| `schedule-give-catch-up-day` | F05 | Date given: a repeater ++ and a delay, both in days. |
| `schedule-give-catch-up-month` | F05 | Date given: a repeater ++ and a delay, both in months. |
| `schedule-give-catch-up-year` | F05 | Date given: a repeater ++ and a delay, both in years. |
| `schedule-give-restart-hour` | F05 | Date given: a repeater .+ and a delay, both in hours. |
| `schedule-give-restart-week` | F05 | Date given: a repeater .+ and a delay, both in weeks. |
| `schedule-give-restart-month` | F05 | Date given: a repeater .+ and a delay, both in months. |
| `schedule-give-restart-year` | F05 | Date given: a repeater .+ and a delay, both in years. |
| `schedule-give-delay-hour` | F05 | Date given: a delay in hours, without repeater. |
| `schedule-give-delay-week` | F05 | Date given: a delay in weeks, without repeater. |
| `schedule-give-delay-month` | F05 | Date given: a delay in months, without repeater. |
| `schedule-give-delay-year` | F05 | Date given: a delay in years, without repeater. |
| `schedule-change-delay` | F05 | Date given: a delay in the new timestamp replaces the old repeater too. |
| `schedule-change-delay-first` | F05 | Date given: cookies written delay first keep their order. |
| `schedule-log-note-cancelled` | F05 | Date given: log = note, note cancelled: the date changes and nothing is recorded. |
| `schedule-same-date-not-first` | F05 | Date given: the date it already has, behind another item: the item goes first and there is no record. |
| `schedule-hostile-two-repeaters` | F05 | Date given: two SCHEDULED items with cookies: the first is replaced and gets the cookies of the last. |
| `schedule-remove-two-items` | F05 | Removal: two SCHEDULED items on the line: both go, and the record gives the date of the last. |
| `schedule-remove-between-others` | F05 | Removal: between two items with one space on each side, no space is left. |
| `schedule-remove-text-after` | F05 | Removal: text after the only item stays and becomes the first line of the body, under the record. |
| `schedule-remove-text-joined` | F05 | Removal: the words before and after the item are joined. |
| `schedule-delay-prompt` | F05 | Two prefix arguments: the cookie is written behind a repeater of the form .+2d/4d, in place and without a record. |
| `schedule-delay-prompt-replaces` | F05 | Two prefix arguments: an old cookie goes and the new one is last. |
| `schedule-change-habit-delay` | F05 | Date given: a delay after a repeater of the form .+2d/4d is lost. |
| `schedule-change-cookies-apart` | F05 | Date given: a delay two spaces after the repeater is lost. |
| `schedule-indented-deep` | F05 | Date given: format.adapt_indentation = true under a title of level 9: a new line at column 10. |
| `schedule-indented-tab-stop` | F05 | Date given: format.adapt_indentation = true under a title of level 7: a new line at column 8. |
| `schedule-log-indented-deep` | F05 | Date given: format.adapt_indentation = true under a title of level 9: the record of the change. |
| `deadline-add` | F06 | Date given: a planning line is created under the headline. |
| `deadline-add-to-closed` | F06 | Date given: CLOSED is removed when a date is set, even on a done entry. |
| `deadline-change-keeps-warning` | F06 | Date given: repeater and warning cookie are kept. |
| `deadline-change-moves-first` | F06 | Date given: the item that changes is taken out and written first: the order of the line changes. |
| `deadline-log-existing-logbook` | F06 | Date given: the record goes to the top of the logbook, after the property drawer; the old time is in the record. |
| `deadline-log-note` | F06 | Date given: log = note: a record with its text. |
| `deadline-remove` | F06 | Removal: the planning line goes when it becomes empty; with its record. |
| `deadline-remove-body` | F06 | Removal: an item of the same kind in the body is removed too. |
| `deadline-remove-keeps-others` | F06 | Removal: the other item stays. |
| `deadline-remove-log-note` | F06 | Removal: with a note. |
| `deadline-warning-prompt` | F06 | Two prefix arguments: org-deadline asks for the day from which to warn and writes the cookie. |
| `planning-schedule-then-deadline` | F06 | Dates given: a schedule, then a deadline, then done: each new item goes first. |
| `deadline-lower-case-change` | F06 | An item written deadline: is changed like DEADLINE:, and written back in capitals; the record quotes the old date. |
| `deadline-lower-case-remove` | F06 | An item written deadline: is removed, and the line with it. |
| `deadline-lower-case-remove-next-to-others` | F06 | Removing a lower-case item leaves the lower-case item of the other kind as it is. |
| `deadline-lower-case-other-item` | F06 | Adding DEADLINE before a lower-case scheduled:, which keeps its spelling: the line is recognised as a planning line. |
| `deadline-lower-case-repeater` | F06 | The repeater of a lower-case item is kept. |
| `deadline-lower-case-in-body` | F06 | A lower-case item in the body is not the planning line and stays; nothing is recorded. |
| `deadline-lower-case-remove-body` | F06 | Removing the date also deletes the items of the body, in either case, and joins the words around them. |
| `deadline-change-keeps-warning-only` | F06 | Date given: a warning without repeater is kept. |
| `deadline-startup-logredeadline` | F06 | Date given: #+STARTUP: logredeadline. |
| `deadline-give-cumulate-hour` | F06 | Date given: a repeater + and a warning, both in hours. |
| `deadline-give-cumulate-day` | F06 | Date given: a repeater + and a warning, both in days. |
| `deadline-give-cumulate-week` | F06 | Date given: a repeater + and a warning, both in weeks. |
| `deadline-give-cumulate-month` | F06 | Date given: a repeater + and a warning, both in months. |
| `deadline-give-cumulate-year` | F06 | Date given: a repeater + and a warning, both in years. |
| `deadline-give-catch-up-hour` | F06 | Date given: a repeater ++ and a warning, both in hours. |
| `deadline-give-catch-up-day` | F06 | Date given: a repeater ++ and a warning, both in days. |
| `deadline-give-catch-up-week` | F06 | Date given: a repeater ++ and a warning, both in weeks. |
| `deadline-give-catch-up-month` | F06 | Date given: a repeater ++ and a warning, both in months. |
| `deadline-give-catch-up-year` | F06 | Date given: a repeater ++ and a warning, both in years. |
| `deadline-give-restart-hour` | F06 | Date given: a repeater .+ and a warning, both in hours. |
| `deadline-give-restart-day` | F06 | Date given: a repeater .+ and a warning, both in days. |
| `deadline-give-restart-week` | F06 | Date given: a repeater .+ and a warning, both in weeks. |
| `deadline-give-restart-month` | F06 | Date given: a repeater .+ and a warning, both in months. |
| `deadline-give-restart-year` | F06 | Date given: a repeater .+ and a warning, both in years. |
| `deadline-give-warning-hour` | F06 | Date given: a warning in hours, without repeater. |
| `deadline-give-warning-day` | F06 | Date given: a warning in days, without repeater. |
| `deadline-give-warning-week` | F06 | Date given: a warning in weeks, without repeater. |
| `deadline-give-warning-month` | F06 | Date given: a warning in months, without repeater. |
| `deadline-give-warning-year` | F06 | Date given: a warning in years, without repeater. |
| `move-crlf` | F07 | A CRLF file. |
| `move-day-body` | F07 | A timestamp of the body moves in the same way; several days at once. |
| `move-day-double-delay` | F07 | A cookie --2d is kept when the user moves the date. |
| `move-day-down-french` | F07 | A French day name becomes the English one. |
| `move-day-inactive` | F07 | An inactive timestamp stays inactive. |
| `move-day-no-name` | F07 | A timestamp without day name gets one. |
| `move-day-range-end` | F07 | The second timestamp of a date range moves alone. |
| `move-day-range-start` | F07 | The first timestamp of a date range moves alone. |
| `move-day-scheduled` | F07 | S-right on the planning line: the day and its name change, in place, and no record is written. |
| `move-day-spaces` | F07 | Several spaces inside a timestamp are reduced, those before a cookie are not. |
| `move-day-title` | F07 | A timestamp in the title: the tags are not realigned. |
| `move-end-hour` | F07 | S-up on the hour of the end: the duration changes. |
| `move-end-hour-with-warning` | F07 | The end moves; repeater and warning stay. |
| `move-end-minute` | F07 | S-up on the minutes of the end, by fifteen. |
| `move-hour` | F07 | S-up on the hour: start and end move together. |
| `move-hour-past-midnight` | F07 | The hours pass midnight: the start changes day, the end is folded into 0-23. |
| `move-hour-single-digit` | F07 | An hour written with one digit gets two. |
| `move-in-block` | F07 | A timestamp in an example block moves too. |
| `move-leap-year` | F07 | S-up on the year from 29 February overflows into March. |
| `move-minute` | F07 | S-up on the minutes goes by steps of five, whatever the start. |
| `move-minute-prefix` | F07 | A prefix argument goes by the exact number of minutes. |
| `move-month-end` | F07 | S-up on the month from 31 January overflows into March. |
| `move-new-date-at-timestamp` | F07 | org-timestamp on a timestamp of the body: a date typed over the proposal drops the range and keeps the repeater. |
| `move-new-range-at-timestamp` | F07 | org-timestamp on a timestamp of the body: a new day with a new range. |
| `move-schedule-range` | F07 | A drag to another day, start and duration, with org-schedule and its prompt: new range, repeater kept, record written. |
| `move-hour-end-past-midnight` | F07 | The end alone passes midnight: it is folded into 0-23 and comes before the start. |
| `move-hour-back-past-midnight` | F07 | S-down on the hour, before midnight: the start goes to the day before, the end is folded. |
| `move-day-habit` | F07 | A repeater of the form .+2d/4d and the delay after it are kept. |
| `move-day-range-both` | F07 | Both timestamps of a date range, one after the other: the whole range moves. |
| `move-new-range-past-midnight` | F07 | org-timestamp on a timestamp of the body: a range typed as 23:00+2 gives 25:00. |
| `move-new-time-at-timestamp` | F07 | org-timestamp on a timestamp of the body without a time: a time is added. |
| `move-new-date-habit` | F07 | org-timestamp on a timestamp with .+2d/4d -1d: a typed date loses the end of the cookies. |
| `move-schedule-keeps-length` | F07 | A drag to another day and time with org-schedule and its prompt: a range as long as before, repeater kept, record written. |
| `move-schedule-end` | F07 | org-schedule and its prompt give the same day and start another end: a record. |
| `move-deadline-keeps-time` | F07 | A deadline goes to another day with org-deadline and its prompt: the time stays, record written. |
| `move-minute-range-both` | F07 | The times of both timestamps of a date range, one after the other: each date follows its own time over midnight. |
| `move-new-end-at-timestamp` | F07 | org-timestamp on a timestamp of the body with a time and no range: an end is added. |
| `move-new-range-to-midnight` | F07 | org-timestamp on a timestamp of the body: a range that now passes midnight gives 24:30. |
| `move-day-long-cookies` | F07 | More than 16 characters after the time: S-right does not find the timestamp. |
| `move-hour-long-cookies` | F07 | The same with S-up on the hour. |
| `move-day-sixteen-characters` | F07 | Sixteen characters after the time, the most that Emacs finds: the date moves. |
| `move-new-date-long-cookies` | F07 | org-timestamp in a timestamp with more than 16 characters after the time: it is not found, and the new one is inserted inside it. |
| `title-accents-crlf` | F08 | Accents, in a CRLF file. |
| `title-comment` | F08 | COMMENT belongs to the title: the new title replaces it. |
| `title-cookie-like` | F08 | A new title that starts with a priority cookie. |
| `title-from-empty` | F08 | An entry with tags and no title. |
| `title-from-empty-bare` | F08 | An entry with stars and one space only. |
| `title-from-empty-bare-spaces` | F08 | No title and no tags, several spaces after the stars. |
| `title-from-empty-spaces` | F08 | No title, several spaces before the tags: one space stays before the new title. |
| `title-keyword-like` | F08 | A new title that starts with a keyword is written as it is: on the next reading it is a keyword. |
| `title-lower-case-cookie` | F08 | A cookie in lower case is no cookie for this command: it belongs to the title. |
| `title-no-tags` | F08 | White space after the title of an entry without tags goes with it. |
| `title-priority-in-title` | F08 | A priority cookie inside the title is replaced with it. |
| `title-priority-in-title-kept` | F08 | A new title with the same cookie inside. |
| `title-replace` | F08 | Keyword, priority and tags stay; the tags are realigned. |
| `title-same` | F08 | The same title: nothing is written, not even the alignment. |
| `title-same-no-final-newline` | F08 | The same title, no final newline: nothing is written, so none is added. |
| `title-spaces-before` | F08 | Extra spaces between keyword and title stay. |
| `title-tab-before` | F08 | A tab between the spaces after the stars and the title belongs to the title. |
| `title-tags-like` | F08 | A new title that ends with a tag group: it becomes the tags, and is aligned as such. |
| `title-tags-like-before-tags` | F08 | A new title that ends with a tag group, before existing tags. |
| `title-to-empty` | F08 | An empty new title. |
| `title-to-empty-no-tags` | F08 | An empty new title in an entry without tags: the space after the stars stays. |
| `title-trailing-space-after-tags` | F08 | White space after the tags stays. |
| `title-trimmed` | F08 | White space around the new title is removed; that inside stays. |
| `property-adapt-indentation` | F09 | format.adapt_indentation = true. |
| `property-adapt-indentation-deep` | F09 | format.adapt_indentation = true under a headline of level 8: nine columns. |
| `property-append` | F09 | A new key goes last. |
| `property-append-indented-like-previous` | F09 | A new line has the indentation of the property above it, not that of the drawer. |
| `property-append-tab-indentation` | F09 | A drawer indented by a tab. |
| `property-append-to-empty-drawer` | F09 | An empty drawer. |
| `property-category-inherited` | F09 | CATEGORY set to the category that the file already gives: nothing is written. |
| `property-create` | F09 | The drawer is created under the headline. |
| `property-create-after-planning` | F09 | The drawer is created under the planning line. |
| `property-create-before-blank-line` | F09 | A blank line follows the headline: it stays below the drawer. |
| `property-create-before-logbook` | F09 | The drawer goes above an existing logbook. |
| `property-create-indented-planning` | F09 | A new drawer has the indentation of the planning line. |
| `property-create-no-final-newline` | F09 | Creating the drawer at the end of a file without final newline adds one. |
| `property-datetree-day` | F09 | The heading of a day that org-datetree-find-date-create has just made: two properties, another value, a removal. |
| `property-datetree-day-blank-lines` | F09 | The heading of a new day at the end of a file with blank lines between headings, then a property. |
| `property-datetree-day-empty-file` | F09 | The date tree of a file without text, then a property of the day. |
| `property-delete-absent` | F09 | A key that is not there: nothing is written. |
| `property-delete-absent-empty-drawer` | F09 | Deleting an absent key from an empty drawer removes the drawer. |
| `property-delete-last` | F09 | Deleting the last property removes the drawer. |
| `property-delete-last-before-drawer` | F09 | Deleting the last property: an ordinary drawer below becomes the property drawer. |
| `property-delete-last-before-planning` | F09 | Deleting the last property: the planning-shaped line below the drawer becomes the planning line. |
| `property-delete-no-final-newline` | F09 | Deleting the last property when the drawer ends the file without newline. |
| `property-delete-one` | F09 | The line goes; key in any letter case. |
| `property-delete-plus-key` | F09 | Deleting A+ removes the A+ lines only. |
| `property-delete-plus-lines` | F09 | Deleting A removes the A+ lines and the duplicates too. |
| `property-empty-value` | F09 | An empty value: no trailing white space. |
| `property-file-level` | F09 | Before the first headline: the drawer goes to the top of the file, above the keywords. |
| `property-file-level-after-id` | F09 | Before the first headline: a property goes below the identifier of the file, in the same drawer. |
| `property-file-level-append` | F09 | Before the first headline: a new key goes last in the drawer below the comments. |
| `property-file-level-blank-before-drawer` | F09 | Before the first headline: the commands do not find a drawer below a blank line, though Org reads it as the drawer of the file. A second one goes above it. |
| `property-file-level-blank-line` | F09 | Before the first headline: a blank line at the top of the file stays below the drawer. |
| `property-file-level-comment-below-keyword` | F09 | Before the first headline: only comments at the very top stay above the drawer, not those below a keyword. |
| `property-file-level-comment-then-blank` | F09 | Before the first headline: the drawer goes directly below the comment, above the blank line. |
| `property-file-level-comments` | F09 | Before the first headline: comments at the top of the file stay above the drawer. |
| `property-file-level-comments-only` | F09 | A file that is a comment without final newline: the drawer goes below. |
| `property-file-level-crlf` | F09 | Before the first headline: a CRLF file. |
| `property-file-level-delete-last` | F09 | Before the first headline: deleting the last property removes the drawer. |
| `property-file-level-delete-one` | F09 | Before the first headline: deleting a property leaves the identifier of the file and the drawer. |
| `property-file-level-empty-file` | F09 | A file without any text: the drawer is the whole file. |
| `property-file-level-headline-first` | F09 | A file that starts with a headline has no place for a drawer of its own: at its start the command acts on the first entry. |
| `property-file-level-newline-only` | F09 | A file that is one empty line: the line stays below the drawer. |
| `property-file-level-no-final-newline` | F09 | Before the first headline: a last line without newline below the drawer stays as it is. |
| `property-file-level-replace` | F09 | Before the first headline: the value is replaced in place. |
| `property-file-level-set-then-delete` | F09 | Before the first headline: a first property and its removal give the text back. |
| `property-file-level-several` | F09 | Before the first headline: a first property, a second, then another value for the first. |
| `property-file-level-text-only` | F09 | Before the first headline: a file of text without keywords or headlines gets the drawer at its top. |
| `property-format` | F09 | format.property_format. |
| `property-format-aligned-right` | F09 | format.property_format with the key aligned to the right and the value padded: the white space at both ends goes. |
| `property-format-no-padding` | F09 | format.property_format without padding. |
| `property-format-wide-key` | F09 | The key is padded by its width on the screen, not by its number of characters. |
| `property-hostile-blank-before-drawer` | F09 | A property drawer after a blank line is an ordinary drawer. |
| `property-hostile-crlf` | F09 | A CRLF file. |
| `property-hostile-invalid-line` | F09 | A drawer with a line that is no property is an ordinary drawer: a new one goes above it. |
| `property-hostile-misplaced-drawer` | F09 | A property drawer below text is an ordinary drawer: a new one is created. |
| `property-indented-drawer` | F09 | An indented drawer gives its indentation to the new line. |
| `property-invalid-key` | F09 | A key with a space is refused. |
| `property-long-key` | F09 | A key longer than the padding: one space. |
| `property-lower-case-drawer` | F09 | A drawer written in lower case is a property drawer. |
| `property-plus-key` | F09 | The key A+ : a line :A+: is written, beside :A:. |
| `property-plus-key-again` | F09 | The key A+ when the entry has one already. |
| `property-plus-key-same` | F09 | The key A+ with the value its line already has: nothing is written. |
| `property-plus-key-several` | F09 | The key A+ when the entry has several: Emacs fails and writes nothing. |
| `property-replace` | F09 | The value is replaced in place. |
| `property-replace-badly-aligned` | F09 | The line is written again in the format, its indentation and spacing included. |
| `property-replace-duplicate` | F09 | A key present twice: the first line is replaced. |
| `property-replace-duplicate-same` | F09 | A key present twice, set to the value of the last line, which is the one that counts: nothing is written. |
| `property-replace-indented-like-previous` | F09 | A line written again has the indentation of the property above it. |
| `property-replace-nil` | F09 | The value nil is no value: the same text is written again in the format. |
| `property-replace-other-case` | F09 | The key found in another letter case takes the case of the command, not that of the file. |
| `property-replace-same` | F09 | The value it already has: nothing is written. |
| `property-replace-same-with-plus-lines` | F09 | The value it has together with its A+ line: nothing is written. |
| `property-replace-with-plus-lines` | F09 | Setting A when A+ lines exist: they stay. |
| `property-value-hostile-end` | F09 | A value that reads :END:. |
| `property-value-kept` | F09 | A value with accents; the white space around it is removed. |
| `ordered-add` | F09 | The property ORDERED gets the value t; no tag is added. |
| `ordered-add-beside` | F09 | ORDERED goes after the other properties. |
| `ordered-remove` | F09 | The second time the property goes, and the drawer with it. |
| `ordered-remove-beside` | F09 | Any value other than nil is removed, in any letter case; other properties stay. |
| `ordered-nil` | F09 | The value nil is no order: it becomes t. |
| `ordered-empty` | F09 | A property without value counts as set: it is removed. |
| `ordered-plus` | F09 | ORDERED+ alone counts as set, and its line goes. |
| `ordered-inherited` | F09 | What the parent has does not count: the entry gets its own. |
| `id-append` | F10 | In an existing drawer, :ID: goes last. |
| `id-create` | F10 | A new drawer under the planning line. |
| `id-after-state` | F10 | ids.ensure = "touched" (DEC-028): a change of state, then an ID. The drawer goes above the record of the state. |
| `id-after-schedule` | F10 | ids.ensure = "touched": a date, then an ID. The drawer goes under the new planning line. |
| `id-after-schedule-adapt-indentation` | F10 | ids.ensure = "touched" with format.adapt_indentation = true: everything that is new is indented. |
| `id-everywhere` | F10 | ids.ensure = "file" (DEC-028): every headline without ID gets one, in document order: archived, commented and empty ones, and headline-like lines in blocks. The text before the first headline gets none. |
| `id-everywhere-complete` | F10 | ids.ensure = "file" when every entry has an ID: nothing is written. |
| `id-everywhere-crlf` | F10 | ids.ensure = "file" on a CRLF file. |
| `id-everywhere-inline-task` | F10 | ids.ensure = "file": an inline task and its END line are headlines like others when org-inlinetask is not loaded, which is the default. |
| `id-existing` | F10 | An entry with an ID, in any letter case, is left alone. |
| `id-existing-empty` | F10 | An empty :ID: is filled. |
| `id-existing-nil` | F10 | The identifier nil is none: it is replaced. |
| `id-existing-plus` | F10 | A line :ID+: alone is an identifier. |
| `id-existing-then-empty` | F10 | An identifier, then an empty :ID: line, which is the one that counts: the first line is replaced. |
| `id-file-level` | F10 | Before the first headline: a drawer at the top of the file. |
| `id-force` | F10 | With a prefix argument, a new ID replaces the old one in place. |
| `id-not-inherited` | F10 | The ID of the parent does not count. |
| `id-upper-case` | F10 | The identifier is written as the generator gives it: on macOS uuidgen gives capitals and Org keeps them. |
| `heading-after-subtree` | F11 | org-insert-heading-respect-content: a sibling after the whole subtree; no blank line where there is none before the entry. |
| `heading-after-subtree-blank-lines` | F11 | blank_before_new_entry = auto: a blank line above the entry gives one on both sides of the new heading; never deletes the one that was there. |
| `heading-after-subtree-blank-always` | F11 | blank_before_new_entry = always adds a blank line on both sides of the new heading. |
| `heading-after-subtree-blank-never` | F11 | blank_before_new_entry = never deletes the blank line at the end of the entry. |
| `heading-after-subtree-blank-always-spaced` | F11 | blank_before_new_entry = always uses the blank line that is there and adds one after the new heading. |
| `heading-after-subtree-two-blanks` | F11 | Two blank lines before the insertion: auto keeps both, never deletes both. |
| `heading-after-subtree-blank-only-before` | F11 | auto looks above the current entry, not at its end: a blank line on both sides of the new heading. |
| `heading-after-subtree-blank-only-after` | F11 | auto, no blank line above the current entry: the one at its end is deleted. |
| `heading-after-subtree-last` | F11 | After the last entry of the file. |
| `heading-after-subtree-last-no-final-newline` | F11 | After the last entry of a file without final newline: no line is merged. |
| `heading-after-subtree-last-blank-no-final-newline` | F11 | The same with a blank line above the entry: auto adds one before the new heading. |
| `heading-after-subtree-last-blank-end` | F11 | Blank lines at the end of the file are deleted when the rule asks for none. |
| `heading-after-subtree-first-of-file` | F11 | First entry of the file: auto looks above the next headline. |
| `heading-after-subtree-first-of-file-spaced` | F11 | First entry of the file: a blank line above the next headline gives one on both sides. |
| `heading-after-subtree-crlf` | F11 | CRLF line endings, no final newline. |
| `heading-after-subtree-level-two` | F11 | The new heading has the level of the entry; a heading without keyword does not touch the cookie of the parent. |
| `heading-after-subtree-variable` | F11 | org-insert-heading with org-insert-heading-respect-content does the same as the command of that name. |
| `heading-after-subtree-command` | F11 | org-insert-heading-after-current gives the same result. |
| `heading-end-of-headline` | F11 | org-insert-heading at the end of the headline: directly below it; the text and the children go to the new heading. |
| `heading-end-of-headline-spaced` | F11 | The same with blank lines around the entries: auto adds one above the new heading. |
| `heading-end-of-headline-tags` | F11 | At the end of a headline with tags, the tags stay. |
| `heading-end-of-headline-drawer` | F11 | org-insert-heading at the end of the headline takes planning line, properties and text away from the entry. |
| `heading-start-of-headline` | F11 | org-insert-heading at the start of the headline: a sibling above it. |
| `heading-start-of-headline-spaced` | F11 | The same with blank lines around the entries: auto keeps one on both sides, never deletes the one above. |
| `heading-middle-of-title` | F11 | org-insert-heading inside the title splits it; keyword and tags stay on the first line. |
| `heading-end-of-text` | F11 | org-insert-heading at the end of the text: a sibling there; the children go to the new heading. |
| `heading-middle-of-text` | F11 | org-insert-heading inside a line of text splits it. |
| `heading-end-of-parent` | F11 | Prefix C-u C-u: after the last sibling, at the end of the parent. |
| `heading-child` | F11 | org-insert-subheading at the end of the headline: a child directly below it, which takes the text of the entry. |
| `heading-child-end-of-text` | F11 | org-insert-subheading at the end of the text: first child, the text stays with the parent. |
| `heading-child-spaced` | F11 | The same with blank lines: auto adds one after the new heading. |
| `heading-child-takes-drawer` | F11 | org-insert-subheading at the end of the headline takes the properties and the text away from the entry. |
| `heading-child-respect-content` | F11 | org-insert-subheading with C-u: last child. |
| `heading-todo` | F11 | org-insert-todo-heading-respect-content: a sibling with the keyword of the entry. |
| `heading-todo-from-done` | F11 | From an entry in a done state: the first keyword. |
| `heading-todo-from-none` | F11 | From an entry without keyword: the first keyword. |
| `heading-todo-second-keyword` | F11 | The keyword of the entry is taken, not the first one of the sequence. |
| `heading-todo-cookie` | F11 | With a keyword, the cookie of the parent is updated. |
| `heading-empty-file` | F11 | In an empty file, respecting content. |
| `heading-file-without-headline` | F11 | In a file without headline and without final newline: at the end. |
| `heading-before-first-headline` | F11 | From the text above the first headline: before that headline; auto leaves three blank lines in all. |
| `heading-empty-file-insert` | F11 | org-insert-heading in an empty file. |
| `heading-byte-order-mark` | F11 | The byte order mark stays first. |
| `heading-odd-levels` | F11 | #+STARTUP: odd: a child has two stars more. |
| `heading-hostile-block` | F11 | A look-alike headline in a block belongs to the entry. |
| `capture-first-child` | F11 | position = first-child: above the first child, below the text of the parent. |
| `capture-last-child` | F11 | position = last-child: after the last child, before the next headline. |
| `capture-top-level-first` | F11 | A target without outline, first-child: before the first headline; auto deletes the blank line that was above it, never keeps it. |
| `capture-top-level-last` | F11 | A target without outline, last-child: at the end of the file. |
| `capture-first-child-spaced` | F11 | Blank lines around the entries: auto deletes the one between the text of the parent and the new entry, never keeps it. |
| `capture-last-child-spaced` | F11 | Blank lines around the entries: auto deletes the one at the end of the parent, never keeps it. |
| `capture-top-level-first-spaced` | F11 | Before the first headline of a file with blank lines: as in capture-top-level-first. |
| `capture-top-level-last-spaced` | F11 | At the end of a file with blank lines: auto adds one, never adds none. |
| `capture-first-child-blank-always` | F11 | blank_before_new_entry = always: a blank line before the new entry, none after it. |
| `capture-last-child-blank-always` | F11 | blank_before_new_entry = always, last child: a blank line before the new entry, none after it. |
| `capture-first-child-blank-never-spaced` | F11 | blank_before_new_entry = never: existing blank lines stay. |
| `capture-last-child-blank-never-spaced` | F11 | blank_before_new_entry = never, last child: existing blank lines stay. |
| `capture-child-of-empty` | F11 | The parent has neither text nor children. |
| `capture-last-child-of-empty` | F11 | The same, last-child. |
| `capture-child-blank-after-text` | F11 | Two blank lines at the end of the parent: auto deletes both, never keeps both. |
| `capture-last-child-blank-after-text` | F11 | The same, last-child. |
| `capture-child-drawers` | F11 | Below planning line, property drawer and logbook of the parent. |
| `capture-no-final-newline` | F11 | The parent ends the file without final newline: no line is merged. |
| `capture-top-level-no-final-newline` | F11 | At the end of a file without final newline. |
| `capture-top-level-blank-end` | F11 | Two blank lines at the end of the file: auto deletes both, never keeps both. |
| `capture-top-level-starts-with-headline` | F11 | The file starts with a headline: the new entry goes above it. |
| `capture-top-level-spaced-starts-with-headline` | F11 | The same with a blank line between the entries: auto writes a blank line at the start of the file. |
| `capture-top-level-preamble-only` | F11 | A file that has only a keyword line. |
| `capture-top-level-empty-file` | F11 | An empty file. |
| `capture-deep-path` | F11 | An outline of two headings. |
| `capture-path-with-keyword` | F11 | A heading is found by its title, without keyword, priority and tags. |
| `capture-path-duplicate` | F11 | Two headings match the outline: refused, nothing written. |
| `capture-path-missing` | F11 | No heading matches the outline: refused, nothing written. |
| `capture-cookie` | F11 | A captured entry with a keyword: the cookie of the parent is updated and its tags realigned. |
| `capture-cookie-without-keyword` | F11 | A captured entry without keyword: the cookie of the parent is brought up to date all the same. |
| `capture-full` | F11 | Keyword, tags, deadline, schedule, properties and text: DEADLINE stands before SCHEDULED, property values are aligned. |
| `capture-tags` | F11 | The tags of the new headline are aligned to the preference. |
| `capture-scheduled-ask-date` | F11 | scheduled = ask: the date given. |
| `capture-scheduled-ask-default` | F11 | scheduled = ask, empty answer: today. |
| `capture-body-special-characters` | F11 | Percent signs, backslashes and quotes of text and properties are written as they are. |
| `capture-body-tab` | F11 | Tabs of the text become spaces, up to the next multiple of eight columns. |
| `capture-body-blank-lines` | F11 | Blank lines at the start of the text and trailing spaces stay; blank lines at its end go. |
| `capture-body-headline` | F11 | Headlines in the text are shifted with the entry. |
| `capture-body-drawer-look-alike` | F11 | An unclosed drawer in the text is written as it is. |
| `capture-empty-title` | F11 | An empty title: the stars and one space. |
| `capture-selected` | F11 | selected = true: first child of the selected entry. |
| `capture-selected-last` | F11 | selected = true, last-child. |
| `capture-selected-no-final-newline` | F11 | selected = true, the entry ends the file without final newline. |
| `capture-crlf` | F11 | CRLF line endings. |
| `capture-byte-order-mark` | F11 | The byte order mark stays first. |
| `capture-hostile-look-alike` | F11 | Look-alike headlines in blocks are neither the target nor its first child. |
| `capture-property-long-key` | F11 | A key longer than the alignment, and an empty value, which leaves trailing spaces. |
| `capture-by-id` | F11 | The parent given by ID. |
| `capture-headline-created` | F11 | Target file+headline of Org: a heading that does not exist is created at the end of the file, which had no final newline. Templates of orgami refuse instead. |
| `capture-empty-lines` | F11 | :empty-lines 1 of Org: a blank line on both sides. No preference exists for it. |
| `capture-stamps` | F11 | The time stamps that Org's templates %t, %T, %u and %U write. |
| `capture-datetree-day-exists` | F11 | The day exists: first child. |
| `capture-datetree-day-exists-last` | F11 | The day exists, last-child. |
| `capture-datetree-day-after` | F11 | The day is created after an earlier one. |
| `capture-datetree-day-between` | F11 | The day is created between two others, although the later one belongs to another month. |
| `capture-datetree-day-before` | F11 | The day is created before a later one. |
| `capture-datetree-month-before` | F11 | The month is created before a later one; never leaves a blank line that auto does not. |
| `capture-datetree-month-after` | F11 | The month is created after an earlier one. |
| `capture-datetree-year-before` | F11 | The year is created before a later one, at the start of the file: a blank line comes first. |
| `capture-datetree-year-after` | F11 | The year is created after an earlier one, in a file without final newline. |
| `capture-datetree-preamble-only` | F11 | A file that has only a keyword line: no blank line. |
| `capture-datetree-empty-file` | F11 | An empty file: a blank line comes first. |
| `capture-datetree-other-headlines` | F11 | Headlines that are no year are passed over. |
| `capture-datetree-blank-lines` | F11 | Blank lines between the headlines of the tree. |
| `capture-datetree-blank-lines-between-days` | F11 | Blank lines between two days are deleted when a day is created there. |
| `capture-datetree-blank-always` | F11 | blank_before_new_entry = always: a blank line before each new headline. |
| `capture-datetree-blank-never-spaced` | F11 | blank_before_new_entry = never: the blank line at the insertion is deleted. |
| `capture-datetree-other-day-names` | F11 | Existing months and days with names in another language are found. |
| `capture-datetree-day-without-name` | F11 | A day without its name is not found: another one is created. |
| `capture-datetree-day-with-keyword-and-tags` | F11 | Tags on the year, a keyword on the month and words after the day do not prevent finding them. |
| `capture-datetree-under-heading` | F11 | A date tree under a heading, one level lower. |
| `capture-datetree-under-heading-existing` | F11 | A date tree under a heading: a year at the top level is not taken for its own. |
| `capture-datetree-property` | F11 | The DATE_TREE property of a heading moves the date tree under it. |
| `capture-datetree-no-final-newline` | F11 | The file ends in the tree without final newline. |
| `capture-datetree-crlf` | F11 | CRLF line endings. |
| `capture-datetree-odd-levels` | F11 | #+STARTUP: odd: the levels of the tree are two stars apart. |
| `capture-datetree-text-under-day` | F11 | Text under the day stays above the entry. |
| `capture-datetree-hostile-block` | F11 | Look-alike years and months in blocks are not found. |
| `capture-datetree-two-years-unsorted` | F11 | Unsorted years: the new year goes before the first later one, although the year exists further down. |
| `capture-datetree-end-of-year` | F11 | The last minute of the year. |
| `capture-first-child-blank-always-spaced` | F11 | blank_before_new_entry = always and a blank line that is there: Emacs deletes it and adds none. |
| `capture-last-child-blank-always-spaced` | F11 | The same, last-child. |
| `heading-start-of-headline-first-of-file` | F11 | At the start of the first headline of the file, a blank line above the next one: auto writes a blank line at the start of the file. |
| `heading-end-of-parent-top-level` | F11 | Prefix C-u C-u on an entry without parent: after its own subtree. |
| `heading-end-of-parent-spaced` | F11 | Prefix C-u C-u: auto looks above the parent, not above the entry. |
| `heading-before-first-headline-close` | F11 | From the text above the first headline without blank line: one is left after the new heading. |
| `heading-before-first-headline-two-blanks` | F11 | From the text above the first headline, two blank lines there. |
| `heading-before-first-headline-blank-always` | F11 | blank_before_new_entry = always and no blank line there: Emacs writes the heading at the end of the line above, which is no headline then. |
| `heading-file-without-headline-blank-always` | F11 | The same in a file without headline. |
| `heading-file-without-headline-blank-end` | F11 | Blank lines at the end of a file without headline are deleted. |
| `heading-child-skipped-level` | F11 | org-insert-subheading above a child two levels lower: that child goes under the new heading. |
| `heading-child-respect-content-spaced` | F11 | org-insert-subheading with C-u and blank lines around the entries. |
| `heading-child-without-text-spaced` | F11 | org-insert-subheading on an entry without text, blank lines around the entries. |
| `heading-todo-child` | F11 | org-insert-todo-subheading with org-insert-heading-respect-content: the last child, but the cookies are counted before the heading becomes one. |
| `capture-top-level-tags` | F11 | At the top level the tags are not aligned: they are one space after the title. |
| `capture-adapt-indentation` | F11 | adapt_indentation: planning line and drawer are indented under the title, the text moves by one column for each level. |
| `capture-adapt-indentation-top-level` | F11 | adapt_indentation at the top level: nothing is indented. |
| `capture-adapt-indentation-deep` | F11 | adapt_indentation, two levels lower. |
| `capture-adapt-indentation-body-headline` | F11 | adapt_indentation with a headline in the text. |
| `capture-title-cookie` | F11 | Cookies in the title of the new entry are filled. |
| `capture-title-cookie-checkboxes` | F11 | Cookies in the title count the checkboxes of the text. |
| `capture-body-cookie` | F11 | What looks like a cookie in the text is replaced too. |
| `capture-empty-title-keyword` | F11 | An empty title after a keyword. |
| `capture-empty-title-tags` | F11 | An empty title between a keyword and tags. |
| `capture-empty-title-top-level` | F11 | An empty title between a keyword and tags, at the top level. |
| `capture-path-letter-case` | F11 | A heading is found whatever the letter case of its title. |
| `capture-path-with-cookie` | F11 | A heading is found without the cookies at both ends of its title. |
| `capture-first-child-skipped-level` | F11 | The first child is two levels lower than its parent: Emacs puts it under the new entry. |
| `capture-top-level-first-skipped-level` | F11 | The first headline is not of the first level: Emacs puts it under the new entry. |
| `capture-top-level-first-blank-start` | F11 | Blank lines at the start of the file: auto leaves one. |
| `capture-blank-lines-of-spaces` | F11 | Lines that only have spaces are blank lines; spaces at the end of a line stay. |
| `capture-top-level-last-blank-always-spaced` | F11 | blank_before_new_entry = always at the end of a file that ends in a blank line: it is deleted and none is added. |
| `capture-body-headline-tags` | F11 | The tags of a headline in the text are aligned when it is shifted. |
| `capture-body-headline-tags-top-level` | F11 | They stay as they are at the top level. |
| `capture-priority` | F11 | Keyword, priority, title and tags. |
| `capture-title-tab` | F11 | A tab in the title becomes spaces, counted from the start of the line before the shift. |
| `capture-datetree-year-in-title` | F11 | A year, a month or a day is found anywhere in a title. |
| `capture-datetree-under-heading-odd` | F11 | #+STARTUP: odd, a date tree under a heading. |
| `capture-datetree-year-before-spaced` | F11 | The year is created at the start of a file with blank lines between the headlines. |
| `capture-datetree-year-before-preamble-spaced` | F11 | The same below a keyword line. |
| `capture-datetree-day-before-spaced` | F11 | The day is created directly under its month, before a later one, with blank lines between the headlines. |
| `capture-datetree-day-before-spaced-last` | F11 | The same, the later day being the last headline. |
| `capture-datetree-blank-always-following` | F11 | blank_before_new_entry = always: year, month and day are created before another headline. |
| `capture-datetree-blank-always-under-heading` | F11 | The same under a heading that another one follows. |
| `capture-datetree-month-exists-elsewhere` | F11 | A month outside its year, and a year without months. |
| `capture-datetree-blank-start` | F11 | A date tree is created in a file that only has blank lines. |
| `capture-datetree-tab-after-keyword` | F11 | A date tree after a headline that is a keyword and a tab: that one loses the tab and becomes a task. |
| `datetree-create-day-exists` | F11 | org-datetree-find-date-create: The day exists: nothing is written. |
| `datetree-create-day-after` | F11 | org-datetree-find-date-create: The day is created after an earlier one. |
| `datetree-create-day-between` | F11 | org-datetree-find-date-create: The day is created between two others. |
| `datetree-create-day-before` | F11 | org-datetree-find-date-create: The day is created before a later one. |
| `datetree-create-day-before-spaced` | F11 | org-datetree-find-date-create: The day is created directly under its month, with blank lines between the headlines. |
| `datetree-create-day-without-name` | F11 | org-datetree-find-date-create: A day without its name is not found: another one is created. |
| `datetree-create-month-before` | F11 | org-datetree-find-date-create: The month is created before a later one. |
| `datetree-create-month-after` | F11 | org-datetree-find-date-create: The month is created after an earlier one. |
| `datetree-create-year-before` | F11 | org-datetree-find-date-create: The year is created before a later one, at the start of the file. |
| `datetree-create-year-before-spaced` | F11 | org-datetree-find-date-create: The same with blank lines between the headlines. |
| `datetree-create-year-after` | F11 | org-datetree-find-date-create: The year is created after an earlier one, in a file without final newline. |
| `datetree-create-preamble-only` | F11 | org-datetree-find-date-create: A file that has only a keyword line. |
| `datetree-create-empty-file` | F11 | org-datetree-find-date-create: An empty file: a blank line comes first. |
| `datetree-create-blank-start` | F11 | org-datetree-find-date-create: A file that only has blank lines. |
| `datetree-create-other-headlines` | F11 | org-datetree-find-date-create: Headlines that are no year are passed over. |
| `datetree-create-blank-lines` | F11 | org-datetree-find-date-create: Blank lines between the headlines of the tree. |
| `datetree-create-blank-lines-between-days` | F11 | org-datetree-find-date-create: Blank lines between two days. |
| `datetree-create-blank-always` | F11 | org-datetree-find-date-create: blank_before_new_entry = always: a blank line before each new headline. |
| `datetree-create-blank-always-following` | F11 | org-datetree-find-date-create: blank_before_new_entry = always: the headlines are created before another one. |
| `datetree-create-blank-never-spaced` | F11 | org-datetree-find-date-create: blank_before_new_entry = never, with a blank line at the place. |
| `datetree-create-property` | F11 | org-datetree-find-date-create: The DATE_TREE property of a heading has the tree under it. |
| `datetree-create-no-final-newline` | F11 | org-datetree-find-date-create: The file ends in the tree without final newline. |
| `datetree-create-crlf` | F11 | org-datetree-find-date-create: CRLF line endings. |
| `datetree-create-odd-levels` | F11 | org-datetree-find-date-create: #+STARTUP: odd: the levels of the tree are two stars apart. |
| `datetree-create-hostile-block` | F11 | org-datetree-find-date-create: Look-alike years and months in blocks are not found. |
| `datetree-create-tab-after-keyword` | F11 | org-datetree-find-date-create: The headline above is a keyword and a tab: it loses the tab and becomes a task. |
| `datetree-period-week-of-last-year` | F11 | org-datetree-find-create-entry, year and week: The first of January is in week 53 of the year before. |
| `datetree-period-week-of-next-year` | F11 | org-datetree-find-create-entry, year and week: The last days of December are in week 1 of the next year. |
| `datetree-period-week-exists` | F11 | org-datetree-find-create-entry, year and week: The week exists, with a word after its number: nothing is written. |
| `datetree-period-week-between` | F11 | org-datetree-find-create-entry, year and week: The week is created between two others; the property WEEK_TREE is not looked at. |
| `datetree-period-month-new` | F11 | org-datetree-find-month-create: The year and the month are created after an earlier year. |
| `datetree-period-month-exists` | F11 | org-datetree-find-month-create: The month exists, with its days: nothing is written. |
| `datetree-period-month-property` | F11 | org-datetree-find-month-create: The DATE_TREE property of a heading has the tree under it. |
| `datetree-period-year-between` | F11 | org-datetree-find-create-entry, year only: The year is created between two others. |
| `datetree-period-year-exists` | F11 | org-datetree-find-create-entry, year only: The year exists: nothing is written. |
| `datetree-period-year-property` | F11 | org-datetree-find-create-entry, year only: The DATE_TREE property is not looked at: the year goes to the top level. |
| `move-subtree-down` | F12 | The entry and its children change places with the next sibling. |
| `move-subtree-up` | F12 | The entry and its children change places with the previous sibling. |
| `move-subtree-down-blank-after` | F12 | The blank line after each entry travels with it. |
| `move-subtree-up-blank-after` | F12 | The blank line after each entry travels with it. |
| `move-subtree-down-two-blanks` | F12 | Two blank lines after the entry travel with it. |
| `move-subtree-down-over-two-blanks` | F12 | Two blank lines after the sibling stay with the sibling. |
| `move-subtree-down-to-end` | F12 | Moved to the end of the file, the entry keeps its blank line, which is then the last line. |
| `move-subtree-down-to-end-no-final-newline` | F12 | The sibling had no final newline: one is added, no line is merged. |
| `move-subtree-down-to-end-blank-no-final-newline` | F12 | The same when a blank line follows the entry. |
| `move-subtree-up-last-no-final-newline` | F12 | The entry had no final newline: one is added, no line is merged. |
| `move-subtree-up-last` | F12 | The blank line of the sibling ends up at the end of the file; none comes between the two. |
| `move-subtree-up-first-after-preamble` | F12 | The blank line after the text of the file stays there. |
| `move-subtree-up-last-blank-lines-at-end` | F12 | Blank lines at the end of the file belong to the last entry and move with it. |
| `move-subtree-down-refused-last` | F12 | Refused when there is no next sibling. |
| `move-subtree-up-refused-first` | F12 | Refused when there is no previous sibling. |
| `move-subtree-down-refused-parent` | F12 | Refused at the end of the parent: an entry never changes parent. |
| `move-subtree-up-refused-parent` | F12 | Refused at the start of the parent, whose text comes first. |
| `move-subtree-down-prefix-two` | F12 | A prefix argument of 2 passes two siblings. |
| `move-subtree-down-children` | F12 | Properties and children follow; the cookie of the parent is left alone. |
| `move-subtree-down-over-deeper` | F12 | Refused when the next headline of the parent is of a higher level, although it has the same parent. |
| `move-subtree-down-tags` | F12 | Tags are not realigned and trailing white space stays. |
| `move-subtree-down-crlf` | F12 | CRLF line endings. |
| `move-subtree-up-byte-order-mark` | F12 | The byte order mark stays first. |
| `move-subtree-down-hostile-block` | F12 | An unescaped star in a block is a headline: it is the next sibling, and the block is cut in two. |
| `move-subtree-down-white-space-lines` | F12 | Lines of white space travel like blank lines. |
| `move-subtree-down-blank-only-between` | F12 | A blank line between two children follows the first one, and separates the parent from the next entry. |
| `move-subtree-up-blank-only-between` | F12 | The blank line of the first child stays with it, at the end of the parent. |
| `refile-last-child` | F12 | Default: last child of the target. Stars adjusted and tags realigned in the whole subtree; properties, text and its indentation untouched. |
| `refile-first-child` | F12 | org-reverse-note-order: first child, after the text of the target. |
| `refile-same-level` | F12 | No level to adjust: a headline without tags is moved as it is. |
| `refile-deeper` | F12 | Three levels down: every headline gets the same number of stars. |
| `refile-shallower` | F12 | Every headline of the subtree loses the same number of stars. |
| `refile-skipped-level` | F12 | Children that skip a level keep the difference. |
| `refile-top-level-last` | F12 | To the top level of the file, at the end. |
| `refile-top-level-first` | F12 | To the top level of the file, before the first headline and after the text of the file. |
| `refile-target-without-children` | F12 | A target with text only: the entry goes after the text. |
| `refile-target-empty` | F12 | A target without text. |
| `refile-target-with-drawers` | F12 | First child: after the planning line, the drawers and the text of the target. |
| `refile-target-blank-lines` | F12 | Blank lines: those at the end of the last child stay before the entry, which brings its own; nothing is added or removed. |
| `refile-target-blank-lines-first` | F12 | As first child: the blank line that follows the text of the target stays above the entry. |
| `refile-without-blank-into-spaced` | F12 | format.blank_before_new_entry does not matter: an entry without blank line at its end is followed directly by the next headline. |
| `refile-blank-inside-kept` | F12 | Blank lines inside the subtree are kept. |
| `refile-two-blanks-after` | F12 | Both blank lines after the entry move with it. |
| `refile-target-last-no-final-newline` | F12 | The target ends the file without final newline: one is added before the entry. |
| `refile-source-last-no-final-newline` | F12 | The entry ends the file without final newline: one is added. |
| `refile-cookies` | F12 | Neither the cookie of the old parent nor that of the new one is updated. |
| `refile-inherited-tags` | F12 | Tags inherited from the old parent and from the file are not written. |
| `refile-into-itself` | F12 | Refused inside the entry itself. |
| `refile-to-own-parent` | F12 | To the parent it already has: the entry becomes the last child. |
| `refile-to-own-parent-already-last` | F12 | To the parent it already has, being its last child already: nothing changes. |
| `refile-crlf` | F12 | CRLF line endings. |
| `refile-log-time` | F12 | org-log-refile = time: a record Refiled on, in the logbook drawer or after the property drawer. |
| `refile-log-time-startup` | F12 | #+STARTUP: logrefile does the same. |
| `refile-log-note` | F12 | org-log-refile = note: the record carries the note. |
| `refile-log-time-logbook` | F12 | The record goes to the existing logbook when log.into_drawer names it; otherwise above the drawer. |
| `refile-adapt-indentation` | F12 | format.adapt_indentation = true: planning line and text are indented by the difference of level. |
| `refile-odd-levels` | F12 | #+STARTUP: odd: child means two stars more. |
| `refile-blank-always` | F12 | format.blank_before_new_entry = always adds no blank line. |
| `refile-hostile-target-look-alike` | F12 | First child: a look-alike headline in a block of the target is passed over. |
| `refile-prompt` | F12 | Through the prompt, without refile.targets: the top-level headings of the file are offered. |
| `refile-file-last-child` | F12 | To another file, last child: same text as inside a file. |
| `refile-file-first-child` | F12 | To another file, first child. |
| `refile-file-top-level-last` | F12 | To the end of another file. |
| `refile-file-top-level-first` | F12 | To the start of another file: before the first headline and after the text of the file. |
| `refile-file-no-final-newline` | F12 | Neither file has a final newline: the target gets one before and one after the entry. |
| `refile-file-no-final-newline-top-level` | F12 | The top level of a file without final newline. |
| `refile-file-blank-lines` | F12 | The blank line at the end of the target stays before the entry, which brings its own. |
| `refile-file-only-entry` | F12 | The source file becomes empty. |
| `refile-file-crlf-to-lf` | F12 | From a CRLF file to a LF file: the text takes the line endings of the target. |
| `refile-file-lf-to-crlf` | F12 | From a LF file to a CRLF file: the text takes the line endings of the target. |
| `refile-file-byte-order-mark` | F12 | First entry of the top level of a file that starts with a byte order mark and a headline: org-refile inserts before the second headline, or at the end when there is none, not before the first. |
| `refile-file-cookies` | F12 | The cookies of both parents are left alone. |
| `refile-file-other-keywords` | F12 | A keyword that the target file does not know stays as text. |
| `refile-file-preamble-only` | F12 | A target file without headline: at the end. |
| `refile-file-preamble-only-first` | F12 | A target file without headline, first position: at the end too. |
| `refile-file-empty` | F12 | An empty target file. |
| `refile-file-new` | F12 | A target file that does not exist is created with the entry alone. |
| `refile-file-id-links` | F12 | The ID and the links are moved as they are. |
| `refile-file-day` | F12 | To the heading of a day in the date tree of another file: the entry is the last one of the day. |
| `refile-two-files-top-level-last` | F12 | An entry of each of two files, one after the other, to the end of a third one. |
| `refile-two-files-first-heading` | F12 | An entry of each of two files, one after the other, under the first heading of a third one. |
| `refile-two-files-day-created` | F12 | The day is created in the date tree of a third file, then an entry of each of two files goes there. |
| `refile-two-files-day-created-between` | F12 | The day is created before a later one in the date tree of a third file, then an entry of each of two files goes there. |
| `refile-two-days-day-created` | F12 | The day is created in a date tree, then an entry of each of two earlier days of the tree goes there. |
| `refile-top-level-first-headline-first` | F12 | The file starts with a headline: org-refile inserts before the second headline of the file, here the entry itself. |
| `refile-log-time-in-children` | F12 | The record goes to the refiled entry, after the blank line that follows its drawer; with a logbook drawer, before it. |
| `refile-top-level-first-steals-children` | F12 | The file starts with a headline that has children: the entry is inserted between that headline and its children, which become children of the entry. |
| `refile-file-top-level-first-steals-children` | F12 | The same in another file. |
| `move-subtree-down-prefix-too-far` | F12 | Refused when there are fewer siblings than the prefix argument says; the entry does not go part of the way. |
| `refile-same-level-tags` | F12 | No level to adjust: the tags of the entry are realigned, those of its children are not. |
| `refile-to-own-parent-already-last-tags` | F12 | To the place it already has: the tags of the entry are realigned, those of its children are not. |
| `refile-to-own-parent-skipped-level` | F12 | To the parent it already has, two levels below it: the entry stays there and comes to the level of a child. |
| `refile-adapt-indentation-deeper` | F12 | format.adapt_indentation = true, three levels down: planning line, drawers and text move by three. |
| `refile-adapt-indentation-shallower` | F12 | format.adapt_indentation = true, three levels up: the text goes up one level at a time, and stops where a line has no more space to lose. |
| `refile-adapt-indentation-log-time` | F12 | format.adapt_indentation = true: the record goes under the title at its new level. |
| `refile-log-note-cancelled` | F12 | org-log-refile = note: a cancelled note leaves no record; the entry is refiled. |
| `refile-log-time-startup-none` | F12 | #+STARTUP: nologrefile wins over org-log-refile. |
| `refile-log-time-drawer-inherited` | F12 | The drawer of the record is that of the LOG_INTO_DRAWER property of the new parent, not of the old one. |
| `refile-log-time-drawer-own` | F12 | A LOG_INTO_DRAWER property of the entry wins over that of the new parent. |
| `refile-file-log-startup` | F12 | #+STARTUP: logrefile counts in the file that the entry goes to. |
| `refile-file-log-startup-source` | F12 | #+STARTUP: logrefile does not count in the file that the entry comes from. |
| `refile-file-odd-levels` | F12 | #+STARTUP: odd counts in the file that the entry goes to. |
| `refile-odd-levels-even` | F12 | #+STARTUP: odd and a target of an even level: the entry goes to the next odd one. |
| `refile-top-level-first-is-first` | F12 | To the first place of the top level, which the entry has: nothing changes. |
| `refile-top-level-first-is-first-with-children` | F12 | The same for an entry that has children: Emacs pastes it before its first child, then deletes the wrong text, and the child is there twice. |
| `refile-two-last` | F12 | Two entries, one after the other, last child. |
| `refile-three-last` | F12 | Three entries of the target file, before and after the target, last child. |
| `refile-file-three-last` | F12 | Three entries to another file, last child. |
| `refile-two-first` | F12 | Two entries, one after the other, first child; the last one goes first, so that they keep their order. |
| `refile-three-first` | F12 | Three entries of the target file, before and after the target, first child; the last one goes first, so that they keep their order. |
| `refile-file-three-first` | F12 | Three entries to another file, first child; the last one goes first, so that they keep their order. |
| `refile-three-top-level-first` | F12 | Three entries to the first place of the top level; the last one goes first, so that they keep their order. |
| `promote-subtree` | F13 | Every headline of the subtree gets one star less, the tags of each are realigned, text and properties are untouched. |
| `demote-subtree` | F13 | Every headline of the subtree gets one star more, the tags of each are realigned, text and properties are untouched. |
| `promote-entry-only` | F13 | The headline alone gets one star less; its children keep their level. |
| `demote-entry-only` | F13 | The headline alone gets one star more; its children keep their level. |
| `promote-subtree-aligned-tags` | F13 | Tags that were aligned stay at the same column under Org's defaults; with column 0 they are brought back to one space. |
| `demote-subtree-aligned-tags` | F13 | Tags that were aligned stay at the same column under Org's defaults; with column 0 they are brought back to one space. |
| `promote-subtree-top-level` | F13 | Refused at level 1; nothing is written. |
| `promote-entry-top-level` | F13 | The entry alone is refused at level 1 as well. |
| `promote-subtree-adapt-indentation` | F13 | format.adapt_indentation = true: planning line, drawer and text lose one space where all the lines of the text have one to lose, and the property lines are rewritten in the property format. |
| `demote-subtree-adapt-indentation` | F13 | format.adapt_indentation = true: planning line and text gain one space, a line without indentation and a block included. |
| `demote-subtree-indented-body` | F13 | format.adapt_indentation = false: an indented body stays as it is. |
| `demote-subtree-odd-levels` | F13 | #+STARTUP: odd: two stars at a time. |
| `promote-subtree-odd-levels` | F13 | #+STARTUP: odd: two stars at a time. |
| `demote-subtree-skipped-level` | F13 | A child that skips a level keeps the difference. |
| `promote-subtree-skipped-level` | F13 | A child that skips a level keeps the difference. |
| `promote-subtree-becomes-parent` | F13 | The siblings that follow become children of the promoted entry. |
| `promote-subtree-parent-cookie` | F13 | The statistics cookie of the old parent is not updated. |
| `demote-subtree-previous-cookie` | F13 | The statistics cookie of the new parent is not updated. |
| `demote-subtree-spaces` | F13 | Spaces after the stars and after the tags stay. |
| `demote-subtree-tabs` | F13 | A star followed by a tab is no headline; a tab before the tags stays with tags column 0. |
| `demote-subtree-crlf` | F13 | CRLF line endings. |
| `promote-subtree-crlf` | F13 | CRLF line endings. |
| `demote-subtree-no-final-newline` | F13 | The missing final newline is added. |
| `demote-subtree-byte-order-mark` | F13 | The byte order mark stays first. |
| `demote-subtree-block` | F13 | Look-alikes in a block are left alone; a star at the start of a line of a drawer is the headline of another entry. |
| `promote-subtree-commented` | F13 | A COMMENT entry with a keyword. |
| `demote-subtree-empty-headline` | F13 | A headline without title at the end: Emacs reports an error, but after having changed every headline. |
| `demote-subtree-one-empty-child` | F13 | A child without title in the middle is demoted like the others. |
| `demote-empty-headline-only` | F13 | An entry without title keeps the space after its stars. |
| `demote-subtree-odd-levels-even` | F13 | #+STARTUP: odd and an even level: the next odd one, so one star more. |
| `promote-subtree-odd-levels-even` | F13 | #+STARTUP: odd and an even level: the odd one before, so one star less. |
| `demote-subtree-adapt-indentation-drawers` | F13 | format.adapt_indentation = true: every line of the property drawer goes under the title in the property format, the logbook and the text gain one space, a blank line none. |
| `promote-subtree-adapt-indentation-drawers` | F13 | format.adapt_indentation = true: every line of the property drawer goes under the title in the property format, the logbook and the text lose one space. |
| `promote-subtree-adapt-indentation-short-line` | F13 | format.adapt_indentation = true: one line of the text has no space to lose, so that the text stays; the drawers above it move. |
| `promote-subtree-adapt-indentation-logbook-unindented` | F13 | format.adapt_indentation = true: a logbook without indentation has nothing to lose, and the text below it stays too. |
| `demote-subtree-adapt-indentation-logbook-unindented` | F13 | format.adapt_indentation = true: drawers and text without indentation: the property drawer goes under the title, the rest gains one space. |
| `demote-subtree-adapt-indentation-preserved-block` | F13 | format.adapt_indentation = true: the lines of a block with the switch -i stay, its delimiters move. |
| `promote-subtree-adapt-indentation-preserved-block` | F13 | format.adapt_indentation = true: the lines of a block with the switch -i do not count, and stay; its delimiters move. |
| `demote-subtree-adapt-indentation-footnote` | F13 | format.adapt_indentation = true: a footnote definition stays. |
| `promote-subtree-adapt-indentation-footnote` | F13 | format.adapt_indentation = true: a footnote definition does not count, and stays. |
| `demote-subtree-adapt-indentation-tabs` | F13 | format.adapt_indentation = true: from column 8 on, new indentation has tabs; a logbook gets a space before each line, blank ones too. |
| `promote-subtree-adapt-indentation-tabs` | F13 | format.adapt_indentation = true: a tab that loses a column becomes spaces. |
| `demote-subtree-adapt-indentation-deep` | F13 | format.adapt_indentation = true: under a headline of level 8 the planning line and the drawer have a tab. |
| `promote-subtree-adapt-indentation-structure` | F13 | format.adapt_indentation = true: a line that would become a headline keeps the whole text where it is. |
| `promote-subtree-adapt-indentation-footnote-structure` | F13 | format.adapt_indentation = true: so does one that would become a footnote definition. |
| `demote-subtree-adapt-indentation-block-switches` | F13 | format.adapt_indentation = true: -i counts after the language of a source block or after another switch, and anywhere on the line of an example. |
| `archive-new-file` | F14 | New archive file with Org's default location: a mode line, the header with the absolute path of the source, then the entry at level 1 with the properties; the path of ARCHIVE_FILE starts with ~. |
| `archive-existing-file` | F14 | Existing archive file: no header, one blank line, then the entry. |
| `archive-existing-file-blank-end` | F14 | The blank line is added even if the archive file ends with one. |
| `archive-existing-file-no-final-newline` | F14 | An archive file without final newline gets one, and no blank line before the entry. |
| `archive-existing-file-empty` | F14 | An empty archive file gets the mode line but not the header. |
| `archive-existing-file-crlf` | F14 | The archive file keeps its CRLF line endings. |
| `archive-existing-file-byte-order-mark` | F14 | The byte order mark of the archive file stays. |
| `archive-twice` | F14 | Two entries archived in turn: the blank line of the first one stays at its end and another is added. |
| `archive-all-properties` | F14 | Properties are appended to the drawer in the order TIME, FILE, OLPATH, CATEGORY, TODO, ITAGS. A tag that the entry has itself is not an inherited one. A slash in a title is not marked in OLPATH. |
| `archive-no-inherited-tags` | F14 | Without parent, keyword or inherited tag, only TIME, FILE and CATEGORY are written. |
| `archive-category-property` | F14 | The category of the entry itself is written too. |
| `archive-already-archived-properties` | F14 | Properties of an earlier archiving are replaced in place. |
| `archive-olpath-links` | F14 | The outline path has the text of a link, without cookie. |
| `archive-location-keyword` | F14 | #+ARCHIVE: with a directory and the name of the file. |
| `archive-location-org-extension` | F14 | A new archive file whose name ends in .org gets no mode line and starts with a blank line. |
| `archive-location-property` | F14 | The ARCHIVE property of a parent wins over #+ARCHIVE:. |
| `archive-location-preference` | F14 | archive.location with a directory. |
| `archive-location-missing-directory` | F14 | Emacs asks before it creates the directory of the archive file. |
| `archive-parent-cookie-of-another` | F14 | After the last child, Emacs updates the cookie of the parent of the next headline, here that of the grandparent; the one of the parent stays wrong. |
| `archive-parent-cookie-of-next` | F14 | After the last child, Emacs updates the cookie of the next headline itself when it has no parent. |
| `archive-location-invalid` | F14 | A location without :: is refused. |
| `archive-location-heading-created` | F14 | A heading that does not exist is created at the end, after a blank line; the entry is its child, after a blank line. |
| `archive-location-heading-existing` | F14 | An existing heading is found although it has tags; the entry goes after its children, after a blank line. |
| `archive-location-heading-blank-lines` | F14 | The blank lines at the end of the heading are replaced: one before the entry, and none after it but its own. |
| `archive-location-heading-same-file` | F14 | A heading of the same file: inherited tags are written on the entry. |
| `archive-location-heading-same-file-created` | F14 | The heading is created in the same file, which had no final newline. |
| `archive-location-heading-from-file` | F14 | %s in the heading is the name of the file. |
| `archive-location-heading-level-two` | F14 | A heading of level 2. |
| `archive-location-heading-without-star` | F14 | A heading without star is ignored: the entry goes to the top level. |
| `archive-location-heading-similar` | F14 | The heading must be the whole line but for its tags: one with a keyword, more words or a comma before it does not count. |
| `archive-location-same-file` | F14 | An empty location: the entry goes to the end of its own file, at level 1. |
| `archive-location-datetree-new` | F14 | datetree/ files the entry under the date of CLOSED; the header loses its last blank lines. |
| `archive-location-datetree-without-closed` | F14 | datetree/ without CLOSED: under today. |
| `archive-location-datetree-existing` | F14 | datetree/ under an existing day: after its last entry, followed by a blank line that Emacs adds. |
| `archive-location-datetree-heading` | F14 | datetree/* Finished: a heading under the day, the entry under it. |
| `archive-last-no-final-newline` | F14 | The last entry of a file without final newline. |
| `archive-only-entry` | F14 | The source file becomes empty. |
| `archive-blank-lines` | F14 | The blank lines after the entry go to the archive with it. |
| `archive-crlf` | F14 | From a CRLF file: the new archive file has LF line endings. |
| `archive-byte-order-mark` | F14 | The byte order mark of the source stays; the archive file gets none. |
| `archive-parent-cookie` | F14 | The cookie of the parent is updated when a sibling follows the entry. |
| `archive-parent-cookie-last-child` | F14 | The cookie of the parent is not updated when the entry was the last child. |
| `archive-hostile-block` | F14 | A look-alike drawer in a block receives no property. |
| `archive-reversed` | F14 | org-archive-reversed-order: before the first entry, without blank line. |
| `archive-mark-done` | F14 | org-archive-mark-done: the entry gets the done keyword, ARCHIVE_TODO keeps the old one. |
| `archive-inherited-tags-written` | F14 | org-archive-subtree-add-inherited-tags = t: inherited tags are written in another file too. |
| `archive-inherited-tags-never` | F14 | org-archive-subtree-add-inherited-tags = nil: not written in the same file either. |
| `archive-without-header` | F14 | org-archive-file-header-format = nil: only the mode line. |
| `archive-context-order` | F14 | The order of the properties is that of org-archive-save-context-info. |
| `archive-local-keywords` | F14 | A keyword of the source file counts as one in the archive file. |
| `archive-special-block-indent` | F14 | The alignment of the existing properties is kept. |
| `archive-sibling-created` | F14 | org-archive-to-archive-sibling: an entry Archive with the tag ARCHIVE is created as last sibling; only ARCHIVE_TIME is written; the cookie of the parent is updated, the new entry not counted. |
| `archive-sibling-existing` | F14 | The existing Archive sibling receives the entry as last child. |
| `archive-sibling-top-level` | F14 | At the top level, the Archive entry goes to the end of the file, which had no final newline. |
| `archive-sibling-blank-lines` | F14 | The Archive entry goes after the blank line of the last sibling; the entry keeps its own. |
| `archive-sibling-without-tag` | F14 | A sibling called Archive without the tag does not count: another one is created. |
| `archive-sibling-only-child` | F14 | The entry was the only child. |
| `archive-tag-add` | F14 | org-toggle-archive-tag adds ARCHIVE after the other tags. |
| `archive-tag-remove` | F14 | Removes ARCHIVE and keeps the other tags. |
| `archive-tag-remove-only` | F14 | Removes the only tag, and the spaces before it. |
| `archive-tag-inherited` | F14 | An inherited ARCHIVE tag does not count: the tag is added. |
| `archive-tags-of-children` | F14 | The tags of every headline whose level changes are placed again. |
| `archive-tags-same-level` | F14 | The level does not change: the blanks before the tags stay as they are. |
| `archive-indented` | F14 | With format.adapt_indentation the new drawer follows the planning line, which is not indented here; the text stays when the level does not change. |
| `archive-indented-drawer` | F14 | The new properties take the indentation of the drawer that exists. |
| `archive-property-format` | F14 | The properties are written in format.property_format. |
| `archive-odd-levels` | F14 | #+STARTUP: odd: at the top level of the archive file nothing differs. |
| `archive-olpath-forms` | F14 | The outline path leaves out the keyword, the priority, COMMENT and the numbers of a cookie, and keeps an empty cookie; a link without text gives its target. |
| `archive-properties-odd-lines` | F14 | Of two lines with one property the first is replaced; a line that adds to a value stays; an empty value is replaced. |
| `archive-existing-org-file-empty` | F14 | An empty archive file whose name ends in .org gets a blank line and no mode line. |
| `archive-location-org-extension-capitals` | F14 | The extension .ORG counts as .org. |
| `archive-location-home` | F14 | A location that starts with ~. |
| `archive-location-same-file-last` | F14 | The entry is the last one of its own file: no blank line remains before it. |
| `archive-location-heading-other-case` | F14 | A heading in other letters. |
| `archive-location-heading-with-tags` | F14 | The location has tags: they are written with the heading. |
| `archive-location-heading-blanks` | F14 | The spaces at the end of the last line of the heading go away with the blank lines. |
| `archive-location-heading-end-of-file` | F14 | The heading ends the file, without final newline. |
| `archive-location-heading-ancestor` | F14 | The entry is already under the heading. |
| `archive-location-heading-just-before` | F14 | The entry follows the heading directly. |
| `archive-location-datetree-end-of-file` | F14 | The day ends the file: no blank line is added. |
| `archive-location-datetree-no-final-newline` | F14 | The day ends the file, without final newline. |
| `archive-location-datetree-blank-lines` | F14 | Of the blank lines after the day, the last one goes after the entry. |
| `archive-location-datetree-day-between` | F14 | The day is created between two others: the blank lines there go away. |
| `archive-location-datetree-month-after` | F14 | The month is created after an earlier one, before a headline that is no date. |
| `archive-location-datetree-year-before` | F14 | The year is created before a later one, after text of the file. |
| `archive-location-datetree-spaced` | F14 | The headlines of the tree are spaced: blank_before_new_entry decides for the new ones. |
| `archive-location-datetree-blank-always` | F14 | blank_before_new_entry = always: a blank line before each new headline of the tree, none before the entry. |
| `archive-location-datetree-heading-existing` | F14 | datetree/* Finished: the heading exists under the day, with blank lines after it. |
| `archive-location-datetree-heading-last` | F14 | datetree/* Finished: the heading ends the day, and the day is followed by another headline. |
| `archive-location-datetree-heading-after` | F14 | datetree/* Finished: the heading is created under a day that has entries and blank lines. |
| `archive-location-datetree-same-file` | F14 | A date tree in the same file. |
| `archive-sibling-other-case` | F14 | A sibling called archive, in other letters, counts. |
| `archive-sibling-last-child` | F14 | The entry was the last child. |
| `archive-location-heading-tab-after-keyword` | F14 | The headline above is a keyword and a tab: it loses the tab and becomes a task. |
| `archive-reversed-new-file` | F14 | archive.newest_first = true: a new archive file. |
| `archive-reversed-new-file-without-header` | F14 | archive.newest_first = true and archive.file_header = false: a new archive file. |
| `archive-reversed-text-only` | F14 | archive.newest_first = true: an archive file without headline. |
| `archive-reversed-empty-file` | F14 | archive.newest_first = true: an empty archive file. |
| `archive-reversed-twice` | F14 | archive.newest_first = true: two entries, to a new archive file. |
| `archive-reversed-headline-first` | F14 | archive.newest_first = true: an archive file that starts with a headline. |
| `archive-reversed-same-file` | F14 | archive.newest_first = true, archive.location = "::": to the first place of its own file. |
| `archive-reversed-same-file-first` | F14 | archive.newest_first = true, archive.location = "::": the first entry of the file. Emacs takes away the copy that it has just made. |
| `archive-reversed-same-file-next` | F14 | archive.newest_first = true, archive.location = "::": the second entry of the file. |
| `archive-reversed-empty-org-file` | F14 | archive.newest_first = true: an empty archive file whose name ends with .org. |
| `archive-context-none` | F14 | archive.context = []: no property is written. |
| `archive-mark-done-other-file` | F14 | archive.mark_done = true: an entry that is done stays as it is. |
| `note-adapt-indentation` | F15 | format.adapt_indentation = true. |
| `note-adapt-indentation-deep` | F15 | format.adapt_indentation = true at level 8: tabs in all lines. |
| `note-adapt-indentation-tab-in-note` | F15 | format.adapt_indentation = true at level 5: the text of the note is at column 8, which is a tab. |
| `note-before-other-drawer` | F15 | A body that starts with another drawer: the new logbook goes above it. |
| `note-blank-line-with-spaces` | F15 | A line of the note that holds spaces alone. |
| `note-block` | F15 | A whole block in a note. |
| `note-block-half` | F15 | A note that opens a block and does not close it. |
| `note-body-blank-end` | F15 | Without drawer, a blank line ends the file. |
| `note-body-blank-end-oldest-first` | F15 | The same with states_order_reversed = false. |
| `note-body-blank-line-oldest-first` | F15 | Without drawer, states_order_reversed = false, a blank line under the headline. |
| `note-body-blank-lines-oldest-first` | F15 | The same with two blank lines. |
| `note-body-blanks-end-unfinished` | F15 | Without drawer, spaces without newline end the file: the record takes their place. |
| `note-body-blanks-end-unfinished-oldest-first` | F15 | The same with states_order_reversed = false. |
| `note-body-no-break-space` | F15 | Without drawer, a text that starts with a no-break space is joined to the record. |
| `note-body-orphan-end` | F15 | Without drawer, an indented :END: line under the headline becomes a part of the record, and the drawer below is read otherwise. |
| `note-body-records-blank-item-oldest-first` | F15 | Without drawer, states_order_reversed = false: a blank line between the State record and another item. |
| `note-body-records-blank-oldest-first` | F15 | Without drawer, states_order_reversed = false: a blank line between the State records and the text. |
| `note-body-records-blanks-oldest-first` | F15 | The same with two blank lines. |
| `note-body-records-indented-oldest-first` | F15 | Without drawer, states_order_reversed = false: indented State records, one of them with a note. |
| `note-body-records-oldest-first` | F15 | Without drawer, states_order_reversed = false: after the State records, before the other items. |
| `note-cancelled` | F15 | A cancelled note: nothing is written. |
| `note-clock-like-line` | F15 | A line of the note that looks like a clock line. |
| `note-comment-line` | F15 | A first line that starts with a hash and a space is dropped, as the instructions of the note buffer are. |
| `note-crlf` | F15 | A CRLF file. |
| `note-drawer-like-line` | F15 | A line :END: in the note closes the drawer too early. |
| `note-drawer-named-end` | F15 | LOG_INTO_DRAWER names a drawer END, whose first line closes it. |
| `note-drawer-named-properties` | F15 | LOG_INTO_DRAWER names the drawer PROPERTIES: a second one is made. |
| `note-drawer-start-like-line` | F15 | A line of the note that opens a drawer, which ends with the logbook. |
| `note-empty` | F15 | An empty note: the heading of the record alone. |
| `note-existing` | F15 | At the top of an existing logbook. |
| `note-existing-blank-end-oldest-first` | F15 | states_order_reversed = false, a blank line at the end of the logbook. |
| `note-existing-blank-first` | F15 | A logbook that starts with a blank line: the record takes its place. |
| `note-existing-blank-first-spaces` | F15 | A logbook that starts with a line of spaces: the record takes its place. |
| `note-existing-blank-only` | F15 | A logbook that holds a blank line alone. |
| `note-existing-blank-only-oldest-first` | F15 | The same with states_order_reversed = false. |
| `note-existing-blanks-end-oldest-first` | F15 | states_order_reversed = false, two blank lines at the end of the logbook. |
| `note-existing-clock` | F15 | A logbook that starts with a clock line. |
| `note-existing-clock-oldest-first` | F15 | The same with states_order_reversed = false. |
| `note-existing-empty` | F15 | An empty logbook. |
| `note-existing-empty-oldest-first` | F15 | An empty logbook, states_order_reversed = false. |
| `note-existing-indented` | F15 | An indented logbook gives its indentation to the record. |
| `note-existing-indented-deep` | F15 | format.adapt_indentation = true at level 8, in an existing logbook indented with a tab and a space, as Org does. |
| `note-existing-indented-deep-spaces` | F15 | The same with a logbook indented with nine spaces: the new record has a tab all the same. |
| `note-existing-items-indented` | F15 | Records indented more than their logbook: the new one follows the logbook. |
| `note-existing-items-indented-oldest-first` | F15 | The same with states_order_reversed = false: the new one follows the records. |
| `note-existing-lower-case` | F15 | A logbook written in lower case. |
| `note-existing-nested-oldest-first` | F15 | states_order_reversed = false, the last record holds a list. |
| `note-existing-oldest-first` | F15 | states_order_reversed = false: at the end of the logbook. |
| `note-existing-tab` | F15 | A logbook indented with a tab: the record is too. |
| `note-existing-tab-oldest-first` | F15 | The same with states_order_reversed = false. |
| `note-existing-text-oldest-first` | F15 | states_order_reversed = false, the logbook ends with indented text. |
| `note-hash-alone` | F15 | A note that is one line starting with a hash and a space. |
| `note-headline-like-line` | F15 | A line of the note that starts with a star is indented like the others and is no headline. |
| `note-keyword-like-line` | F15 | A line of the note that declares keywords is written as it is. |
| `note-leading-blanks` | F15 | Blank lines and spaces at the start of a note. |
| `note-lines` | F15 | Several lines, a blank one, a list and an indented line. |
| `note-logbook-in-item` | F15 | A logbook inside a list item. |
| `note-logbook-in-quote` | F15 | A logbook inside a quote block. |
| `note-new` | F15 | New logbook under the headline, or a record in the body. |
| `note-no-final-newline` | F15 | The headline ends the file without newline. |
| `note-planning` | F15 | Under a planning line, without property drawer. |
| `note-planning-indented` | F15 | Under an indented planning line, whose indentation the record and the new logbook take. |
| `note-planning-like-line` | F15 | Lines of the note that look like a planning line. |
| `note-properties-indented` | F15 | Under an indented property drawer. |
| `note-trailing-space` | F15 | White space at the end of a note: a no-break and an ideographic space go, a vertical tab stays. |
| `note-two-logbooks` | F15 | Two logbooks: the first one is used. |
| `clock-in-full-entry` | F16 | A new drawer goes after planning line and property drawer. |
| `clock-in-bare` | F16 | An entry without text. |
| `clock-in-no-final-newline` | F16 | The headline ends the file without final newline. |
| `clock-in-blank-lines` | F16 | The drawer goes before the blank line that follows the headline. |
| `clock-in-drawer-true` | F16 | log.clock_into_drawer = true: drawer LOGBOOK when log.into_drawer is empty. |
| `clock-in-drawer-false` | F16 | log.clock_into_drawer = false: the line goes in the body, where the drawer would be. |
| `clock-in-drawer-named` | F16 | log.clock_into_drawer with a name. |
| `clock-in-drawer-true-named-log` | F16 | log.clock_into_drawer = true uses the drawer of log.into_drawer. |
| `clock-in-existing-logbook` | F16 | The line goes to the top of the existing logbook, above notes. |
| `clock-in-existing-logbook-drawer-named` | F16 | Clock lines of the logbook are taken out of it and put in the new drawer; the new line comes second, below the oldest. |
| `clock-in-existing-logbook-drawer-false` | F16 | The line goes above the first clock line of the entry, inside the logbook. |
| `clock-in-existing-logbook-not-reversed` | F16 | log.states_order_reversed = false: the line goes to the end of the logbook. |
| `clock-in-empty-logbook` | F16 | An empty logbook is used. |
| `clock-in-existing-lines` | F16 | Clock lines of the body are moved to a new drawer in reverse order, and the new line comes second. |
| `clock-in-existing-lines-drawer-false` | F16 | log.clock_into_drawer = false: above the first clock line. |
| `clock-in-existing-lines-not-reversed-drawer-false` | F16 | log.states_order_reversed = false: the line goes between the first clock line and the second, not after the last. |
| `clock-in-existing-lines-scattered` | F16 | Clock lines scattered in the text are gathered in the new drawer, and the blank line above one of them is deleted. |
| `clock-in-hostile-logbook-in-block` | F16 | A look-alike drawer and clock line in a block are left alone. |
| `clock-in-other-drawer` | F16 | The new drawer goes above another drawer of the body. |
| `clock-in-logbook-after-text` | F16 | A logbook below text is used where it is. |
| `clock-in-indented-logbook` | F16 | The line takes the indentation of the drawer. |
| `clock-in-adapt-indentation` | F16 | format.adapt_indentation = true indents the drawer and the line. |
| `clock-in-crlf` | F16 | CRLF line endings. |
| `clock-in-tags-untouched` | F16 | The tags are not realigned. |
| `clock-in-log-into-drawer-property` | F16 | The CLOCK_INTO_DRAWER property wins over the preference. |
| `clock-in-log-into-drawer-other-property` | F16 | The LOG_INTO_DRAWER property counts only when log.clock_into_drawer is true. |
| `clock-in-switch-state` | F16 | clock.in_state changes the keyword. |
| `clock-in-dangling-ignored` | F16 | Another entry of an open file has an unfinished clock: Emacs asks first; with i it is left as it is. |
| `clock-in-dangling-cancelled` | F16 | The same, answered C: the unfinished line goes, and the drawer that becomes empty. |
| `clock-in-dangling-kept` | F16 | The same, answered K 30: the line is finished 30 minutes after its start. |
| `clock-in-dangling-same-entry` | F16 | An unfinished clock in the entry itself: left as it is, and a second one is started. |
| `clock-out` | F16 | Clocking out completes the line: two hyphens, the end, and the duration. |
| `clock-out-drawer-false` | F16 | The same without drawer. |
| `clock-out-zero` | F16 | A clock of no length stays. |
| `clock-out-seconds` | F16 | Twenty seconds that cross a minute count as one minute: the duration is that between the written times. |
| `clock-out-seconds-same-minute` | F16 | Fifty-eight seconds within one minute count as nothing. |
| `clock-out-over-midnight` | F16 | Ten hours or more: two digits, one space less. |
| `clock-out-ten-hours` | F16 | Exactly ten hours. |
| `clock-out-hundred-hours` | F16 | Durations are in hours, never in days. |
| `clock-out-before-start` | F16 | An end before the start gives a wrong duration: one hour five minutes backwards is written -2:55. |
| `clock-out-zero-removed` | F16 | org-clock-out-remove-zero-time-clocks: the line is removed, with the drawer it was alone in. |
| `clock-out-zero-removed-existing-logbook` | F16 | The same in a logbook that has a note: only the line is removed. |
| `clock-out-note` | F16 | org-log-note-clock-out: the note goes below the line, as a list item without heading. |
| `clock-out-note-startup` | F16 | #+STARTUP: lognoteclock-out does the same; a note of two lines is indented. |
| `clock-out-note-cancelled` | F16 | A cancelled note leaves the finished line. |
| `clock-out-note-drawer-false` | F16 | The note below a line of the body. |
| `clock-out-without-clock` | F16 | Refused when no clock runs. |
| `clock-out-switch-state` | F16 | clock.out_state changes the keyword, with its own logging. |
| `clock-out-when-done` | F16 | Entering a done state stops the clock of the entry. |
| `clock-out-when-done-kept` | F16 | org-clock-out-when-done = nil: the clock goes on. |
| `clock-rounding-five` | F16 | org-clock-rounding-minutes = 5: both ends are rounded. |
| `clock-twice` | F16 | The second clock goes above the first. |
| `clock-twice-drawer-false` | F16 | The same without drawer. |
| `clock-switch-entry` | F16 | Clocking in elsewhere stops the running clock at the same minute. |
| `clock-same-entry-again` | F16 | Clocking in the entry that is running changes nothing. |
| `clock-switch-file` | F16 | The running clock is in another file: both files change. |
| `clock-cancel` | F16 | Cancelling removes the line, and the drawer it was alone in. |
| `clock-cancel-existing-logbook` | F16 | Cancelling leaves the rest of the logbook. |
| `clock-cancel-drawer-false` | F16 | Cancelling without drawer. |
| `clock-cancel-without-clock` | F16 | Refused when no clock runs. |
| `clock-cancel-existing-lines` | F16 | Cancelling does not put back the clock lines that clocking in had moved. |
| `clock-log-order` | F16 | A note after a clock: in the same logbook when log.into_drawer names it; under Org's defaults above the drawer. |
| `clock-crlf` | F16 | CRLF line endings. |
| `clock-in-logbook-blank-first` | F16 | A blank line at the top of the logbook stays, below the new line. |
| `clock-in-logbook-blank-last-not-reversed` | F16 | log.states_order_reversed = false: the line goes below the blank lines at the end of the logbook. |
| `clock-in-logbook-blank-only-not-reversed` | F16 | log.states_order_reversed = false and a logbook with blank lines only: the line goes above them. |
| `clock-in-logbook-items-indented-not-reversed` | F16 | log.states_order_reversed = false: the line takes the indentation of the list above it. |
| `clock-in-logbook-text-last-not-reversed` | F16 | log.states_order_reversed = false: the line takes the indentation of the first line of the paragraph above it. |
| `clock-in-logbook-items-indented` | F16 | The line at the top takes the indentation of the drawer, not of the list below it. |
| `clock-in-logbook-lower-case` | F16 | A logbook whose name is in lower case is used. |
| `clock-in-two-logbooks` | F16 | The first logbook is used. |
| `clock-in-logbook-in-item` | F16 | A logbook in a list item is used. |
| `clock-in-logbook-tab-indented` | F16 | A logbook indented with a tab. |
| `clock-in-adapt-indentation-deep` | F16 | format.adapt_indentation = true at level nine: tabs, then spaces. |
| `clock-in-drawer-false-blank-lines` | F16 | log.clock_into_drawer = false: the line goes above the blank lines under the headline. |
| `clock-in-drawer-false-adapt-indentation` | F16 | log.clock_into_drawer = false and format.adapt_indentation = true. |
| `clock-in-one-line-not-reversed-drawer-false` | F16 | log.states_order_reversed = false: above the only clock line, not below it. |
| `clock-in-lines-below-text-drawer-false` | F16 | log.clock_into_drawer = false: the new line takes the indentation of the first line of the paragraph above it. |
| `clock-in-lines-below-list-drawer-false` | F16 | log.clock_into_drawer = false: the same below a list. |
| `clock-in-lines-below-drawer-drawer-false` | F16 | log.clock_into_drawer = false: the same below a drawer. |
| `clock-in-lines-below-block-drawer-false` | F16 | log.clock_into_drawer = false: the same below a block. |
| `clock-in-lines-indented-drawer-false` | F16 | log.clock_into_drawer = false: the first clock line is indented, the new one above it is not. |
| `clock-in-lines-lower-case-drawer-false` | F16 | log.clock_into_drawer = false: a clock line whose word is in lower case counts. |
| `clock-in-drawer-number` | F16 | The CLOCK_INTO_DRAWER property is a number: no drawer before there are so many lines. |
| `clock-in-drawer-number-one` | F16 | The CLOCK_INTO_DRAWER property is 1: a drawer for the first line. |
| `clock-in-drawer-number-not-reached` | F16 | The CLOCK_INTO_DRAWER property is 3: the second line goes above the first. |
| `clock-in-drawer-number-reached` | F16 | The CLOCK_INTO_DRAWER property is 2: with the second line, both go to a new drawer. |
| `clock-in-drawer-number-existing` | F16 | The CLOCK_INTO_DRAWER property is 5, but there is a logbook: it is used. |
| `clock-in-drawer-property-nil` | F16 | The CLOCK_INTO_DRAWER property is nil: no drawer. |
| `clock-in-drawer-property-t` | F16 | The CLOCK_INTO_DRAWER property is t: the drawer of log.into_drawer, else LOGBOOK. |
| `clock-in-dangling-same-entry-cancelled` | F16 | An unfinished clock in the entry itself, answered C: the new line goes to a new drawer. |
| `clock-in-dangling-same-entry-kept` | F16 | An unfinished clock in the entry itself, answered K 30. |
| `clock-out-by-hand` | F16 | An unfinished clock written by hand, with a foreign day name, that org-clock-in-resume takes up: the start stays as it is. |
| `clock-out-by-hand-trailing-blanks` | F16 | The same with blanks at the end of the line, for which Emacs asks nothing: they go away. |
| `clock-out-note-indented` | F16 | The note takes the indentation of the clock line. |
| `clock-out-note-tab-indented` | F16 | The same in a deep logbook: tabs, then spaces. |
| `clock-out-note-empty` | F16 | An empty note writes nothing. |
| `clock-out-note-above-notes` | F16 | The note goes above the older notes of the logbook. |
| `clock-out-note-below-notes` | F16 | log.states_order_reversed = false: the note goes below the line, at the end of the logbook. |
| `clock-out-note-list` | F16 | A note with an empty line, a list and blanks at both ends. |
| `clock-out-empty-logbook-in-child` | F16 | Clocking out also deletes the empty logbook of a child. |
| `clock-out-empty-logbook-below` | F16 | Clocking out also deletes another empty logbook of the entry. |
| `clock-out-when-done-record` | F16 | Entering a done state with a mark: the clock is stopped and the record goes above it. |
| `clock-out-when-done-repeater` | F16 | Completing a repeating entry stops its clock. |
| `clock-out-when-done-same-state` | F16 | Entering the done state that the entry already has stops the clock. |
| `clock-out-when-done-other-done` | F16 | From one done state to another: the clock is stopped. |
| `clock-out-when-done-active` | F16 | Entering a state that is not done: the clock goes on. |
| `clock-out-when-done-child` | F16 | Completing the parent: the clock of its child goes on. |
| `clock-out-when-done-note` | F16 | #+STARTUP: lognoteclock-out: entering a done state asks for no note of the clock. |
| `clock-switch-entry-note-cancelled` | F16 | #+STARTUP: lognoteclock-out: clocking in elsewhere asks for the note of the clock that stops. |
| `clock-cancel-below-empty-drawer` | F16 | Cancelling a clock below an empty drawer also deletes that drawer. |
| `clock-cancel-blank-logbook` | F16 | Cancelling also deletes a logbook in which only a blank line is left. |
| `clock-cancel-empty-logbook` | F16 | Cancelling also deletes a logbook that was there and empty. |
| `clock-in-dangling-file-kept` | F16 | The unfinished clock is in another file, answered K 30: both files change. |
| `clock-in-drawer-from-two` | F16 | log.clock_into_drawer = 2: the first line goes in the body. |
| `clock-in-drawer-from-two-reached` | F16 | log.clock_into_drawer = 2: with the second line, both go to a new drawer. |
| `clock-in-drawer-from-two-property` | F16 | A CLOCK_INTO_DRAWER property wins over log.clock_into_drawer = 2. |
| `clock-in-drawer-from-one` | F16 | log.clock_into_drawer = 1: the first line goes to a drawer. |
| `clock-rounding-start-down` | F16 | clock.rounding_minutes = 5: the nearest multiple is before now. |
| `clock-rounding-start-up` | F16 | clock.rounding_minutes = 5: the nearest multiple is to come, so that the start is one before it. |
| `clock-rounding-start-exact` | F16 | clock.rounding_minutes = 5: a multiple that is exactly now is not in the past. |
| `clock-rounding-start-seconds` | F16 | clock.rounding_minutes = 5: a multiple that is some seconds ago. |
| `clock-rounding-half` | F16 | clock.rounding_minutes = 10: of two multiples that are as near, the even one. |
| `clock-rounding-half-up` | F16 | clock.rounding_minutes = 10: the same half of the hour, the other way. |
| `clock-rounding-hour` | F16 | clock.rounding_minutes = 60: the end may be to come. |
| `clock-rounding-seven` | F16 | clock.rounding_minutes = 7: multiples start again at each hour. |
| `clock-rounding-midnight` | F16 | clock.rounding_minutes = 15: the start falls on the day before. |
| `clock-rounding-when-done` | F16 | clock.rounding_minutes = 5: entering a done state rounds the end too. |
| `clock-rounding-switch` | F16 | clock.rounding_minutes = 5: the clock that runs is stopped by starting another. |
| `clock-out-zero-other-drawer` | F16 | clock.remove_zero = true: a drawer whose clocks went elsewhere stays, empty. |
| `clock-out-zero-body` | F16 | clock.remove_zero = true, log.clock_into_drawer = false: the line in the body is removed. |
| `clock-out-zero-named-drawer` | F16 | clock.remove_zero = true, clocks in a drawer of their own. |
| `clock-out-zero-other-clocks` | F16 | clock.remove_zero = true: the other clocks stay. |
| `clock-out-not-zero-kept` | F16 | clock.remove_zero = true: a clock of a minute stays. |
| `clock-out-zero-no-note` | F16 | clock.remove_zero = true, log.clock_out_note = true: no note is asked for a line that is removed. |
| `clock-out-zero-rounded` | F16 | clock.remove_zero = true, clock.rounding_minutes = 5: what counts is the rounded length. |
| `clock-out-zero-switch` | F16 | clock.remove_zero = true: starting another clock removes the one that did not last. |
| `clock-out-when-done-zero` | F16 | clock.remove_zero = true: entering a done state removes the clock that did not last. |
| `clock-out-when-done-zero-record` | F16 | clock.remove_zero = true: the same with a record of the state. |
| `clock-out-when-done-zero-repeater` | F16 | clock.remove_zero = true: completing a repeating entry whose only clock did not last. |
| `clock-out-when-done-kept-repeater` | F16 | clock.out_when_done = false: completing a repeating entry, the clock goes on. |
| `clock-in-switch-state-already` | F16 | An entry that has the state of clock.in_state already: only the line of the clock. |
| `clock-in-switch-state-from-none` | F16 | clock.in_state on an entry without a state. |
| `clock-in-switch-state-title` | F16 | A title that begins with the word of clock.in_state counts as that state for Emacs: no keyword. |
| `clock-in-switch-state-unknown` | F16 | clock.in_state is no keyword of the file: Emacs fails and starts no clock. |
| `clock-out-switch-state-unknown` | F16 | clock.out_state is no keyword of the file: Emacs fails after it has completed the line. |
| `clock-in-switch-state-log-time` | F16 | The record of the change of clock.in_state goes above the line of the clock. |
| `clock-in-switch-state-log-note` | F16 | The note of the change of clock.in_state goes above the line of the clock. |
| `clock-in-switch-state-log-note-cancelled` | F16 | A cancelled note leaves the state and the clock. |
| `clock-in-switch-state-log-not-reversed` | F16 | log.states_order_reversed = false: the line of the clock, then the record. |
| `clock-in-switch-state-log-drawers` | F16 | Records and clocks go in drawers of their own. |
| `clock-in-switch-state-log-body` | F16 | Without drawer for either, the record is above the line of the clock. |
| `clock-in-switch-state-log-existing` | F16 | A logbook that has a clock and a record. |
| `clock-in-switch-state-reopen` | F16 | clock.in_state on an entry that is done takes CLOSED away. |
| `clock-in-switch-state-done` | F16 | clock.in_state is a done state: the clock starts on the entry that it completes. |
| `clock-in-switch-state-repeat` | F16 | clock.in_state is a done state of an entry that repeats: its date moves, and the clock starts. |
| `clock-in-switch-state-cookie` | F16 | The cookie above counts the entry that clock.in_state completes, and the tags of both move. |
| `clock-in-switch-state-blocked` | F16 | An entry that has to wait keeps its state and its clock starts. |
| `clock-out-switch-state-blocked` | F16 | An entry that has to wait keeps its state and its clock stops. |
| `clock-out-switch-state-already` | F16 | An entry that has the state of clock.out_state already. |
| `clock-out-switch-state-from-none` | F16 | clock.out_state on an entry without a state. |
| `clock-out-switch-state-log-time` | F16 | The record of the change of clock.out_state goes above the line of the clock. |
| `clock-out-switch-state-closed` | F16 | clock.out_state completes the entry with log.done = time. |
| `clock-out-switch-state-closing-note` | F16 | The same with log.done = note: only the closing note is asked for. |
| `clock-out-switch-state-clock-note` | F16 | A note of the clock and a state without record: the note goes below the line. |
| `clock-out-switch-state-clock-note-log-time` | F16 | A note of the clock and a record of the state: Emacs forgets the record. |
| `clock-out-switch-state-clock-note-log-note` | F16 | A note of the clock and one of the state: Emacs asks for the first only. |
| `clock-out-switch-state-zero-removed` | F16 | clock.remove_zero: the line goes away, and the state changes. |
| `clock-out-switch-state-repeat` | F16 | clock.out_state completes an entry that repeats: its date moves and it goes on. |
| `clock-out-when-done-switch-state` | F16 | Marking an entry done stops its clock, and clock.out_state does not count. |
| `clock-out-when-done-kept-switch-state` | F16 | clock.out_when_done = false and a clock that is stopped after the entry was done. |
| `clock-switch-entry-states` | F16 | Clocking in elsewhere gives the entry whose clock stops the state of clock.out_state. |
| `clock-switch-entry-states-log-time` | F16 | The same with a record of each change: Emacs forgets that of the entry whose clock stops. |
| `clock-same-entry-again-switch-state` | F16 | Clocking in the entry that is running changes nothing, whatever its state. |
| `clock-in-switch-state-repeat-log-none` | F16 | log.repeat = none and a clock that starts: LAST_REPEAT is not written, as no clock is there yet. |
| `clock-out-switch-state-repeat-log-none` | F16 | log.repeat = none and a clock that stops: LAST_REPEAT is written. |
| `clock-cancel-switch-state` | F16 | Cancelling a clock changes no state. |
| `cookie-add-keyword` | F17 | Adding a keyword to a child changes the total. |
| `cookie-checkbox` | F17 | COOKIE_DATA checkbox: a state change does not touch the cookie. |
| `cookie-checkboxes-and-children` | F17 | A parent with checkboxes and children, no COOKIE_DATA: the state change counts the children. |
| `cookie-command` | F17 | org-update-statistics-cookies on the headline itself. |
| `cookie-command-all` | F17 | With a prefix argument, all cookies of the file. |
| `cookie-command-checkboxes` | F17 | org-update-statistics-cookies on an entry with checkboxes and children: the checkboxes win. |
| `cookie-command-no-children` | F17 | org-update-statistics-cookies on an entry without child: [0/0] and [100%]. |
| `cookie-crlf` | F17 | A CRLF file. |
| `cookie-empty-forms` | F17 | [/] and [%] both filled, and a cookie in the middle of the title. |
| `cookie-fraction` | F17 | [n/m] of the parent counts the direct children that have a keyword. |
| `cookie-in-link` | F17 | A cookie inside a link or verbatim text is not updated. |
| `cookie-level-mixed` | F17 | Children of different levels: those with the level of the changed entry count. |
| `cookie-level-skip` | F17 | Children two levels below the parent. |
| `cookie-no-children-with-keyword` | F17 | Removing the last keyword gives [0/0] and [0%]. |
| `cookie-not-in-grandparent` | F17 | Only the direct parent is updated; the grandparent counts its own children when one of them changes. |
| `cookie-parent-done-does-not-propagate` | F17 | A parent whose cookie becomes 100% keeps its state. |
| `cookie-percent` | F17 | [%] is rounded down. |
| `cookie-realigns-parent-tags` | F17 | A cookie that changes length realigns the tags of the parent. |
| `cookie-recursive` | F17 | COOKIE_DATA recursive: all descendants with a keyword count. |
| `cookie-recursive-from-below` | F17 | COOKIE_DATA recursive on the top entry, state changed two levels below: every level up to it is updated. |
| `cookie-recursive-stops-at-owner` | F17 | The update stops at the entry that holds COOKIE_DATA. |
| `cookie-unchanged-value-keeps-tags` | F17 | A cookie whose value does not change leaves the headline of the parent alone, badly aligned tags included. |
| `cookie-command-items` | F17 | org-update-statistics-cookies on an entry with checkboxes: the cookies of the text and of the items too; no box changes. |
| `cookie-command-all-items` | F17 | With a prefix argument, the cookies of all items and texts of the file, before the first headline too. |
| `cookie-not-hierarchical` | F17 | checkboxes.hierarchical = false: the command counts the boxes of every level. |
| `cookie-not-hierarchical-all` | F17 | checkboxes.hierarchical = false: the same for the whole file. |
| `checkbox-check` | F18 | An empty box becomes [X]; there is no cookie. |
| `checkbox-uncheck` | F18 | [X] becomes [ ]. |
| `checkbox-partial-to-checked` | F18 | [-] becomes [X]. |
| `checkbox-without-box` | F18 | An item without box is left alone. |
| `checkbox-add-box` | F18 | Prefix C-u adds an empty box after the bullet. |
| `checkbox-remove-box` | F18 | Prefix C-u removes the box and one space. |
| `checkbox-set-partial` | F18 | Prefix C-u C-u sets [-]. |
| `checkbox-set-partial-without-box` | F18 | Prefix C-u C-u leaves an item without box alone. |
| `checkbox-set-partial-parent` | F18 | [-] on an item whose children are all unchecked: the state computed from the children wins. |
| `checkbox-child-one-of-two` | F18 | One child of two: the parent becomes [-], and the cookies of its line are updated. |
| `checkbox-child-last` | F18 | The last child: the parent becomes [X]. |
| `checkbox-child-unchecked` | F18 | A child is unchecked: the parent goes from [X] to [-]. |
| `checkbox-parent-with-children` | F18 | Toggling a parent does nothing to the boxes, which follow the children; its cookies are brought up to date. |
| `checkbox-parent-with-all-checked` | F18 | A parent whose children are all checked cannot be unchecked. |
| `checkbox-grandparent` | F18 | The state goes up through every level. |
| `checkbox-child-of-item-without-box` | F18 | A parent without box gets none. |
| `checkbox-child-without-box-between` | F18 | An item without box stops the state from going up. |
| `checkbox-child-partial` | F18 | [-] on a child: the parent becomes [-]. |
| `checkbox-wrong-parent-fixed-elsewhere` | F18 | Every parent box of the list that disagrees with its children is corrected, here one of another item. |
| `checkbox-headline-cookie` | F18 | The cookies of the headline count the items of the first level, and its tags are realigned. |
| `checkbox-headline-cookie-recursive` | F18 | COOKIE_DATA recursive: items of every level count; [-] does not count as done. |
| `checkbox-headline-cookie-todo` | F18 | COOKIE_DATA todo: the cookie does not count boxes. |
| `checkbox-headline-cookie-checkbox` | F18 | COOKIE_DATA checkbox: the cookie counts boxes although the entry has children with a keyword. |
| `checkbox-headline-cookie-with-children` | F18 | Without COOKIE_DATA, toggling a box counts boxes even if the entry has children with a keyword. |
| `checkbox-not-hierarchical` | F18 | org-checkbox-hierarchical-statistics = nil: items of every level count. |
| `checkbox-parent-headline-cookie` | F18 | The cookie of the parent entry does not count the boxes of a child entry. |
| `checkbox-cookie-in-text` | F18 | A cookie in the text is updated too, and counts the boxes of the whole entry. |
| `checkbox-cookies-of-two-lists` | F18 | The boxes of all lists of the entry are counted together. |
| `checkbox-cookie-in-block` | F18 | A cookie in a block or in verbatim text is not updated. |
| `checkbox-cookie-stale-elsewhere` | F18 | Every cookie of the entry is brought up to date, here that of another item; the box of that item as well. |
| `checkbox-ordered-blocked` | F18 | ORDERED: an item cannot be checked while an earlier one is unchecked. |
| `checkbox-ordered-first` | F18 | ORDERED: the first item can be checked. |
| `checkbox-ordered-uncheck-first` | F18 | ORDERED: unchecking an item unchecks those that follow. |
| `checkbox-on-headline` | F18 | On the headline: every item with a box gets the state opposite to that of the first one; children entries and the logbook are left out. |
| `checkbox-on-headline-mixed` | F18 | On the headline, the first item being checked: all are unchecked. |
| `checkbox-on-headline-without-item` | F18 | On the headline of an entry without list: refused. |
| `checkbox-not-on-item` | F18 | On a line of text: refused. |
| `checkbox-in-drawer` | F18 | An item in a drawer; the cookie of the headline counts it. |
| `checkbox-in-quote` | F18 | An item in a quote block; the cookie of the headline counts it. |
| `checkbox-in-example` | F18 | A line of an example block is no item: refused. |
| `checkbox-description` | F18 | An item of a description list. |
| `checkbox-description-add-box` | F18 | The box goes before the term. |
| `checkbox-numbered-counter` | F18 | The box stands after the counter [@3]. |
| `checkbox-other-bullets` | F18 | Bullet + and an indented list. |
| `checkbox-star-bullet` | F18 | Bullet *, which must be indented. |
| `checkbox-wrong-numbering-and-indent` | F18 | Wrong numbers, extra spaces and unusual indentation are left as they are. |
| `checkbox-mixed-bullets` | F18 | Different bullets in one list are left as they are. |
| `checkbox-multi-line-item` | F18 | The text of the item, with a blank line and a block, is left as it is. |
| `checkbox-cursor-in-continuation` | F18 | On the second line of an item: refused. |
| `checkbox-deep-indentation` | F18 | Indentation is kept. |
| `checkbox-tab-indentation` | F18 | Indentation by a tab is kept. |
| `checkbox-trailing-spaces` | F18 | Trailing white space is kept. |
| `checkbox-lower-case-x` | F18 | [x] is read as an item without the state [X]: it becomes [X], not [ ]. |
| `checkbox-crlf` | F18 | CRLF line endings, parent and cookie included. |
| `checkbox-no-final-newline` | F18 | The missing final newline is added. |
| `checkbox-blank-lines-between` | F18 | Blank lines between items are kept. |
| `checkbox-radio-list` | F18 | A list with #+attr_org: :radio t: checking an item unchecks the others. |
| `checkbox-before-first-headline` | F18 | A list before the first headline, and a cookie there. |
| `checkbox-list-indent-offset` | F18 | format.list_indent_offset = 2: toggling a box does not reindent the list. |
| `checkbox-cookie-realigns-tags` | F18 | A cookie that changes length: the tags of the headline are realigned. |
| `checkbox-lower-case-x-child` | F18 | [x] on a child counts in the cookies, not as done, and says nothing to the parent. |
| `checkbox-spaces-after-bullet` | F18 | The bullet of an item whose box changes keeps one space after it; the other items are left as they are. |
| `checkbox-add-box-counter` | F18 | Prefix C-u after the counter [@3]: no space is added after the box. |
| `checkbox-add-box-empty-item` | F18 | Prefix C-u on an item without text. |
| `checkbox-remove-box-spaces` | F18 | Prefix C-u with several spaces around the box. |
| `checkbox-remove-box-counter` | F18 | Prefix C-u removes the box after the counter [@3]. |
| `checkbox-remove-box-child` | F18 | Prefix C-u on a child: the parent follows the other children, and the cookies count one box less. |
| `checkbox-ordered-nested` | F18 | ORDERED: unchecking a child unchecks every box after it, at any level, and the parent follows. |
| `checkbox-ordered-only-child` | F18 | ORDERED: the only child of an item cannot be unchecked while a later box is checked, as its parent comes before it. |
| `checkbox-ordered-nil` | F18 | ORDERED: nil does not block. |
| `checkbox-radio-list-without-box` | F18 | In a radio list every item of the level gets a box, nested items keep theirs. |
| `checkbox-radio-list-uncheck` | F18 | In a radio list the checked item is unchecked. |
| `checkbox-radio-list-nested` | F18 | A radio list inside an item: the parent follows its children. |
| `checkbox-radio-nil` | F18 | :radio nil: an ordinary list. |
| `checkbox-cookie-in-markup` | F18 | A cookie in bold text, in the description of a link or in a footnote is updated; one in verbatim text or in the target of a link is not. |
| `checkbox-cookie-in-table` | F18 | A cookie in the cell of a table is not updated. |
| `checkbox-cookie-in-term` | F18 | A cookie in the term of a description item counts the children of the item. |
| `checkbox-cookie-in-footnote` | F18 | A cookie in a footnote definition counts the boxes of the whole entry. |
| `checkbox-cookie-in-containers` | F18 | A cookie in a drawer or in a block counts the boxes that are there; in a verse block there are none. |
| `checkbox-cookie-of-item-with-block` | F18 | A list in a block of an item, before the other boxes of the list, hides them from the cookies. |
| `checkbox-cookie-of-item-before-block` | F18 | A list in a block of an item, after the first box of the list, is not counted. |
| `checkbox-cookie-of-grandparent` | F18 | The cookie of an item counts its children only, and not those of a child without box. |
| `checkbox-cookie-recursive-items` | F18 | COOKIE_DATA recursive, in any letter case: the cookie of an item counts what is under it at every level. |
| `checkbox-cookie-todo-items` | F18 | COOKIE_DATA todo: the cookies of the text and of the items are left alone too. |
| `checkbox-without-box-stale-cookie` | F18 | On an item without box, the cookies of the entry are brought up to date, and a wrong parent box is corrected. |
| `checkbox-cookie-same-value-realigns` | F18 | The tags of the headline are realigned also when its cookie is right. |
| `checkbox-file-properties` | F18 | ORDERED and COOKIE_DATA of the drawer before the first headline. |
| `checkbox-in-item-block` | F18 | A list in a block of an item: the item around the block does not follow it. |
| `checkbox-on-headline-several-lists` | F18 | On the headline: every list follows, in blocks and drawers of the text too, but not in the drawers directly under the headline. |
| `link-insert-plain` | F19 | org-insert-link: A file and a title, with a description. |
| `link-insert-no-description` | F19 | org-insert-link: No description. |
| `link-insert-brackets` | F19 | org-insert-link: Brackets in the target and in the description, whose blanks go away. |
| `link-insert-backslashes` | F19 | org-insert-link: Backslashes before a bracket and at the end of the target are doubled, the others stay. |
| `link-insert-relative-beside` | F19 | org-insert-link: With links.file_paths relative: a file beside, as a whole. |
| `link-insert-relative-below` | F19 | org-insert-link: With links.file_paths relative: a place in a file of a folder below. |
| `link-insert-relative-above` | F19 | org-insert-link: With links.file_paths relative: a place in a file of the folder above. |
| `link-insert-relative-same-file` | F19 | org-insert-link: With links.file_paths relative: a place in the file itself: no path. |
| `link-insert-absolute-beside` | F19 | org-insert-link: With links.file_paths absolute: a file beside, as a whole. |
| `link-insert-absolute-below` | F19 | org-insert-link: With links.file_paths absolute: a place in a file of a folder below. |
| `link-insert-absolute-above` | F19 | org-insert-link: With links.file_paths absolute: a place in a file of the folder above. |
| `link-insert-absolute-outside` | F19 | org-insert-link: With links.file_paths absolute: a file that is not under the home. |
| `link-insert-absolute-same-file` | F19 | org-insert-link: With links.file_paths absolute: a place in the file itself: no path. |
| `cut-middle` | F20 | Without blank lines: the entry with its children, nothing else. |
| `cut-blank-lines` | F20 | Blank lines after the entry go with it, those before stay. |
| `cut-last` | F20 | The last entry of a file: the blank line before it stays at the end of the file. |
| `cut-last-no-final-newline` | F20 | The last entry of a file without final newline. |
| `cut-only` | F20 | The only entry: the file becomes empty. |
| `cut-only-after-preamble` | F20 | The only entry after text of the file. |
| `cut-parent-cookie` | F20 | The statistics cookie of the parent is not updated. |
| `cut-last-child` | F20 | The blank line after the last child goes with it, although it separates the parent from the next entry. |
| `cut-trailing-spaces-lines` | F20 | Lines of white space count as blank lines: those after the entry go, those before stay. |
| `cut-prefix-two` | F20 | A prefix argument of 2 removes the next sibling too. |
| `cut-crlf` | F20 | CRLF line endings. |
| `cut-byte-order-mark` | F20 | The byte order mark stays when the first entry goes. |
| `cut-hostile-block` | F20 | An unescaped star at the start of a line in a block is a headline: the entry ends there and the block is cut in two. |
| `cut-hostile-comma-block` | F20 | Lines that start with an escaped star in a block belong to the entry. |
| `cut-deeper-child-first` | F20 | Children that skip a level go with the entry. |
| `cut-only-no-final-newline` | F20 | The only entry of a file, without final newline: the file becomes empty. |
| `capture-new-file` | F21 | A file that does not exist: it contains the entry and nothing else. |
| `capture-new-file-last` | F21 | The same, last-child. |
| `capture-new-file-full` | F21 | The same with keyword, schedule and text. |
| `capture-new-file-blank-always` | F21 | blank_before_new_entry = always: the new file starts with a blank line. |
| `capture-new-file-in-new-directory` | F21 | Emacs asks before it creates the directory of the new file. |
| `capture-new-file-path` | F21 | An outline in a file that does not exist: refused, no file is created. |
| `capture-new-file-datetree` | F21 | A date tree in a file that does not exist: the file starts with a blank line. |
| `capture-then-schedule-top-level` | F11 | A captured task, then org-schedule: at the end of a file. |
| `capture-then-schedule-adapt-indentation` | F11 | A captured task, then org-schedule: at the top level with format.adapt_indentation = true, which the command follows and the template does not. |
| `capture-then-schedule-datetree` | F11 | A captured task, then org-schedule: under its day in a date tree. |
| `capture-then-schedule-selected` | F11 | A captured task, then org-schedule: under the selected entry, with a text. |
| `capture-then-schedule-selected-adapt-indentation` | F11 | A captured task, then org-schedule: under the selected entry with format.adapt_indentation = true. |
| `capture-title-cookie-checkboxes-nested` | F11 | Cookies in the title and boxes on two levels, checkboxes.hierarchical = true. |
| `capture-title-cookie-checkboxes-not-hierarchical` | F11 | Cookies in the title and boxes on two levels, checkboxes.hierarchical = false. |
| `edit-structure-demote` | M8-T08 | The headline alone goes down; the caret in the title. |
| `edit-structure-demote-adapt-indentation` | M8-T08 | With adapted indentation the text moves with the headline; the caret in it. |
| `edit-structure-demote-adapt-indentation-first-letter` | M8-T08 | The caret before the first letter of an indented line. |
| `edit-structure-demote-adapt-indentation-line-start` | M8-T08 | The caret at the start of an indented line. |
| `edit-structure-demote-caret-afterkeyword` | M8-T08 | The place of the caret after a demotion: afterkeyword. |
| `edit-structure-demote-caret-afterstars` | M8-T08 | The place of the caret after a demotion: afterstars. |
| `edit-structure-demote-caret-keyword` | M8-T08 | The place of the caret after a demotion: keyword. |
| `edit-structure-demote-caret-laststar` | M8-T08 | The place of the caret after a demotion: laststar. |
| `edit-structure-demote-caret-title` | M8-T08 | The place of the caret after a demotion: title. |
| `edit-structure-demote-keyword-only` | M8-T08 | A headline that ends in its keyword, the caret there: a space is added. |
| `edit-structure-demote-keyword-only-end-of-text` | M8-T08 | The same at the end of a text without final newline. |
| `edit-structure-demote-odd` | M8-T08 | In a file of odd levels a headline gets two stars. |
| `edit-structure-demote-region` | M8-T08 | All the headlines of a selection go down; the caret first. |
| `edit-structure-demote-region-caret-after-keyword` | M8-T08 | A selection whose caret is just after a keyword. |
| `edit-structure-demote-region-mid-line` | M8-T08 | A selection that starts inside a headline does not take that headline. |
| `edit-structure-demote-region-next-line-start` | M8-T08 | A selection that ends at the start of a headline does not take it. |
| `edit-structure-demote-region-one-line` | M8-T08 | A selection inside one headline changes nothing. |
| `edit-structure-demote-subtree` | M8-T08 | The entry and its children go down. |
| `edit-structure-demote-subtree-from-body` | M8-T08 | From the text of the entry, with its children. |
| `edit-structure-drawer` | M8-T08 | A drawer at the start of an empty line. |
| `edit-structure-drawer-accents` | M8-T08 | A name with letters of any language, digits, a hyphen and an underscore. |
| `edit-structure-drawer-before-text` | M8-T08 | At the start of a line of text the drawer goes above it. |
| `edit-structure-drawer-end-of-file` | M8-T08 | At the end of a text, after its final newline. |
| `edit-structure-drawer-end-of-text` | M8-T08 | At the end of a text without final newline. |
| `edit-structure-drawer-headline-end` | M8-T08 | At the end of a headline. |
| `edit-structure-drawer-in-line` | M8-T08 | Inside a line the drawer cuts it. |
| `edit-structure-drawer-indented` | M8-T08 | On an indented line. |
| `edit-structure-drawer-invalid-name` | M8-T08 | A name with a space is refused. |
| `edit-structure-drawer-line-end` | M8-T08 | At the end of a line there is a blank line after the drawer. |
| `edit-structure-drawer-region` | M8-T08 | Around the lines of a selection; the caret goes to the end of its text. |
| `edit-structure-drawer-region-adapt-indentation` | M8-T08 | With adapted indentation, at the start of the entry. |
| `edit-structure-drawer-region-after-blank` | M8-T08 | What is above the selected lines: blank. |
| `edit-structure-drawer-region-after-block` | M8-T08 | What is above the selected lines: block. |
| `edit-structure-drawer-region-after-comment` | M8-T08 | What is above the selected lines: comment. |
| `edit-structure-drawer-region-after-drawer` | M8-T08 | What is above the selected lines: drawer. |
| `edit-structure-drawer-region-after-fixed` | M8-T08 | What is above the selected lines: fixed. |
| `edit-structure-drawer-region-after-footnote` | M8-T08 | What is above the selected lines: footnote. |
| `edit-structure-drawer-region-after-indented` | M8-T08 | Lines without indentation after an indented paragraph. |
| `edit-structure-drawer-region-after-keyword` | M8-T08 | What is above the selected lines: keyword. |
| `edit-structure-drawer-region-after-list` | M8-T08 | What is above the selected lines: list. |
| `edit-structure-drawer-region-after-list2` | M8-T08 | What is above the selected lines: list2. |
| `edit-structure-drawer-region-after-list3` | M8-T08 | What is above the selected lines: list3. |
| `edit-structure-drawer-region-after-paragraph` | M8-T08 | What is above the selected lines: paragraph. |
| `edit-structure-drawer-region-after-planning` | M8-T08 | What is above the selected lines: planning. |
| `edit-structure-drawer-region-after-properties` | M8-T08 | What is above the selected lines: properties. |
| `edit-structure-drawer-region-after-rule` | M8-T08 | What is above the selected lines: rule. |
| `edit-structure-drawer-region-after-table` | M8-T08 | What is above the selected lines: table. |
| `edit-structure-drawer-region-blank-lines` | M8-T08 | Blank lines at both ends of the selection stay outside. |
| `edit-structure-drawer-region-block` | M8-T08 | Around a block with indented text. |
| `edit-structure-drawer-region-end-at-line-start` | M8-T08 | A selection that ends at the start of a line does not take it. |
| `edit-structure-drawer-region-end-of-text` | M8-T08 | A selection to the end of a text without final newline. |
| `edit-structure-drawer-region-file-start` | M8-T08 | Lines at the start of a file. |
| `edit-structure-drawer-region-headline` | M8-T08 | A selection with a headline is refused. |
| `edit-structure-drawer-region-indented` | M8-T08 | Indented lines: the drawer is indented as Emacs indents a line there. |
| `edit-structure-drawer-region-indented-first` | M8-T08 | Indented lines at the start of the entry. |
| `edit-structure-drawer-region-indented-inside` | M8-T08 | Only the first line has no indentation. |
| `edit-structure-drawer-region-keyword` | M8-T08 | Around a keyword line. |
| `edit-structure-drawer-region-list` | M8-T08 | Around a list. |
| `edit-structure-drawer-region-mid-line` | M8-T08 | Around whole lines, wherever the selection starts and ends. |
| `edit-structure-drawer-region-nested-list` | M8-T08 | Around a list with several depths. |
| `edit-structure-drawer-region-table` | M8-T08 | Around a table. |
| `edit-structure-move-blank-after-list` | M8-T08 | The caret on the blank line after a list. |
| `edit-structure-move-blank-line` | M8-T08 | The caret on the blank line after a paragraph: the paragraph moves. |
| `edit-structure-move-blank-line-down` | M8-T08 | The same, down. |
| `edit-structure-move-blank-under-headline` | M8-T08 | The caret on a blank line under the headline. |
| `edit-structure-move-block-down-caption` | M8-T08 | A block moves with its caption. |
| `edit-structure-move-block-down-caret-in-caption` | M8-T08 | The caret in the caption. |
| `edit-structure-move-block-up` | M8-T08 | A block moves as a whole, the caret in it. |
| `edit-structure-move-clock` | M8-T08 | A clock line passes another. |
| `edit-structure-move-comment` | M8-T08 | A comment passes a paragraph. |
| `edit-structure-move-drawer` | M8-T08 | A drawer, the caret on its first line. |
| `edit-structure-move-drawer-end-line` | M8-T08 | A drawer, the caret on its last line. |
| `edit-structure-move-first-of-section-up` | M8-T08 | The first paragraph under a planning line and a drawer does not pass a headline. |
| `edit-structure-move-fixed-width` | M8-T08 | Lines of fixed width pass a paragraph. |
| `edit-structure-move-footnote` | M8-T08 | A footnote definition, the caret on its label. |
| `edit-structure-move-in-drawer` | M8-T08 | A paragraph inside a drawer. |
| `edit-structure-move-keyword-line` | M8-T08 | A keyword line passes a paragraph. |
| `edit-structure-move-paragraph-before-headlines` | M8-T08 | Text before the first headline. |
| `edit-structure-move-paragraph-different-indent` | M8-T08 | Indented text keeps its indentation. |
| `edit-structure-move-paragraph-down` | M8-T08 | A paragraph passes the one below, the blank lines stay. |
| `edit-structure-move-paragraph-down-end` | M8-T08 | The last paragraph of the text does not go down. |
| `edit-structure-move-paragraph-down-last` | M8-T08 | The last paragraph of an entry does not go down. |
| `edit-structure-move-paragraph-down-last-line` | M8-T08 | The paragraph below has no final newline. |
| `edit-structure-move-paragraph-down-over-block` | M8-T08 | A paragraph passes a block. |
| `edit-structure-move-paragraph-down-over-table` | M8-T08 | A paragraph passes a table. |
| `edit-structure-move-paragraph-in-block` | M8-T08 | A paragraph inside a quote block. |
| `edit-structure-move-paragraph-in-block-first` | M8-T08 | The first paragraph of a quote block does not leave it. |
| `edit-structure-move-paragraph-in-block-last` | M8-T08 | The last paragraph of a quote block does not leave it. |
| `edit-structure-move-paragraph-joined` | M8-T08 | Two elements without blank line between them: a paragraph and a rule. |
| `edit-structure-move-paragraph-up` | M8-T08 | A paragraph passes the one above, the blank lines stay. |
| `edit-structure-move-paragraph-up-first` | M8-T08 | The first paragraph of an entry does not go up. |
| `edit-structure-move-paragraph-up-last-line` | M8-T08 | The paragraph that goes up has no final newline. |
| `edit-structure-move-paragraph-up-over-caption` | M8-T08 | A paragraph passes a block with its caption. |
| `edit-structure-move-paragraph-up-over-drawer` | M8-T08 | A paragraph passes a drawer. |
| `edit-structure-move-paragraph-up-over-list` | M8-T08 | A paragraph passes a whole list. |
| `edit-structure-move-paragraph-up-over-planning` | M8-T08 | A paragraph passes the planning line, which is none then. |
| `edit-structure-move-paragraph-up-over-properties` | M8-T08 | A paragraph passes the property drawer, which is none then. |
| `edit-structure-move-region-lines-down` | M8-T08 | Selected lines pass the line below; the caret first. |
| `edit-structure-move-region-lines-down-end-at-line-start` | M8-T08 | The same, down. |
| `edit-structure-move-region-lines-down-last-line` | M8-T08 | The line below has no final newline. |
| `edit-structure-move-region-lines-end-at-line-start` | M8-T08 | A selection that ends at the start of a line does not take it. |
| `edit-structure-move-region-lines-one` | M8-T08 | One selected line, in part. |
| `edit-structure-move-region-lines-over-blank` | M8-T08 | Selected lines pass a blank line. |
| `edit-structure-move-region-lines-up` | M8-T08 | Selected lines pass the line above; the selection stays. |
| `edit-structure-move-region-lines-up-last-line` | M8-T08 | Selected lines at the end of a text without final newline. |
| `edit-structure-move-region-subtrees-down` | M8-T08 | Two selected entries pass the one below. |
| `edit-structure-move-region-subtrees-down-caret-first` | M8-T08 | The selection made upwards, from inside a headline. |
| `edit-structure-move-region-subtrees-down-end-at-headline` | M8-T08 | The same, down. |
| `edit-structure-move-region-subtrees-down-last-line` | M8-T08 | The entry below has no final newline. |
| `edit-structure-move-region-subtrees-end-at-headline` | M8-T08 | A selection that ends at the start of the next headline does not take it. |
| `edit-structure-move-region-subtrees-up` | M8-T08 | Two selected entries pass the one above. |
| `edit-structure-move-region-subtrees-up-first` | M8-T08 | There is no entry above. |
| `edit-structure-move-region-subtrees-up-last-line` | M8-T08 | The last entry has no final newline. |
| `edit-structure-move-rule` | M8-T08 | A rule passes a paragraph. |
| `edit-structure-move-subtree-down` | M8-T08 | The entry with its children passes the one below. |
| `edit-structure-move-subtree-down-last` | M8-T08 | The last entry of its parent does not go down. |
| `edit-structure-move-subtree-down-last-line` | M8-T08 | The last entry has no final newline. |
| `edit-structure-move-subtree-up` | M8-T08 | The entry with its children passes the one above; the caret stays in the title. |
| `edit-structure-move-subtree-up-first` | M8-T08 | The first entry does not go up. |
| `edit-structure-move-subtree-up-last-line` | M8-T08 | The entry that moves has no final newline. |
| `edit-structure-move-subtree-up-last-line-blank` | M8-T08 | The entry above ends in a blank line, the one that moves has no final newline. |
| `edit-structure-promote` | M8-T08 | The headline alone goes up; the caret in the title. |
| `edit-structure-promote-adapt-indentation-blanks` | M8-T08 | The caret in the indentation that goes away. |
| `edit-structure-promote-before-headlines` | M8-T08 | Before the first headline nothing goes up. |
| `edit-structure-promote-caret-afterkeyword` | M8-T08 | The place of the caret after a promotion: afterkeyword. |
| `edit-structure-promote-caret-afterstars` | M8-T08 | The place of the caret after a promotion: afterstars. |
| `edit-structure-promote-caret-aftertext` | M8-T08 | The place of the caret after a promotion: aftertext. |
| `edit-structure-promote-caret-attags` | M8-T08 | The place of the caret after a promotion: attags. |
| `edit-structure-promote-caret-beforetags` | M8-T08 | The place of the caret after a promotion: beforetags. |
| `edit-structure-promote-caret-blanktags` | M8-T08 | The place of the caret after a promotion: blanktags. |
| `edit-structure-promote-caret-end` | M8-T08 | The place of the caret after a promotion: end. |
| `edit-structure-promote-caret-intags` | M8-T08 | The place of the caret after a promotion: intags. |
| `edit-structure-promote-caret-keyword` | M8-T08 | The place of the caret after a promotion: keyword. |
| `edit-structure-promote-caret-laststar` | M8-T08 | The place of the caret after a promotion: laststar. |
| `edit-structure-promote-caret-stars` | M8-T08 | The place of the caret after a promotion: stars. |
| `edit-structure-promote-caret-start` | M8-T08 | The place of the caret after a promotion: start. |
| `edit-structure-promote-caret-title` | M8-T08 | The place of the caret after a promotion: title. |
| `edit-structure-promote-region` | M8-T08 | All the headlines of a selection go up, once each; the selection stays. |
| `edit-structure-promote-region-top-level` | M8-T08 | A selection with a headline of the first level. |
| `edit-structure-promote-subtree` | M8-T08 | The entry and its children go up. |
| `edit-structure-promote-top-level` | M8-T08 | The first level does not go up. |
| `edit-structure-properties` | M8-T08 | A property drawer under the headline; the caret stays in the text. |
| `edit-structure-properties-adapt-indentation` | M8-T08 | With adapted indentation the drawer is under the title. |
| `edit-structure-properties-blank-line` | M8-T08 | A blank line under the headline. |
| `edit-structure-properties-body-start` | M8-T08 | The caret at the start of the text. |
| `edit-structure-properties-exists` | M8-T08 | An entry that has one keeps it. |
| `edit-structure-properties-file` | M8-T08 | Before the first headline: the drawer of the file, at its top. |
| `edit-structure-properties-file-comment` | M8-T08 | Below the comments at the top. |
| `edit-structure-properties-file-start` | M8-T08 | The caret at the start of the file. |
| `edit-structure-properties-headline-end` | M8-T08 | The caret at the end of the headline. |
| `edit-structure-properties-next-headline` | M8-T08 | An entry without text. |
| `edit-structure-properties-only-headline` | M8-T08 | The headline is the last line and has no newline. |
| `edit-structure-properties-only-headline-newline` | M8-T08 | The headline is the last line. |
| `edit-structure-properties-planning` | M8-T08 | Below the planning line, with its indentation. |
| `edit-structure-stamp` | M8-T08 | An active timestamp at the caret, without time. |
| `edit-structure-stamp-day-names` | M8-T08 | Day names in another language. |
| `edit-structure-stamp-headline` | M8-T08 | In a headline the tags stay where they are. |
| `edit-structure-stamp-inactive` | M8-T08 | An inactive one. |
| `edit-structure-stamp-range` | M8-T08 | With a range of times. |
| `edit-structure-stamp-replace` | M8-T08 | On a timestamp: it is replaced. |
| `edit-structure-stamp-replace-active-by-inactive` | M8-T08 | The same the other way. |
| `edit-structure-stamp-replace-after` | M8-T08 | The caret just after a timestamp is on it. |
| `edit-structure-stamp-replace-before` | M8-T08 | The caret just before a timestamp is on it. |
| `edit-structure-stamp-replace-between` | M8-T08 | Between two timestamps that touch, the first one. |
| `edit-structure-stamp-replace-comment` | M8-T08 | In a comment and without day name. |
| `edit-structure-stamp-replace-headline` | M8-T08 | In a headline: the tags stay where they are. |
| `edit-structure-stamp-replace-inactive-by-active` | M8-T08 | The command decides whether it is active. |
| `edit-structure-stamp-replace-planning` | M8-T08 | On the planning line. |
| `edit-structure-stamp-replace-range` | M8-T08 | By a range of times. |
| `edit-structure-stamp-replace-range-after-first` | M8-T08 | Just after the first date of a range. |
| `edit-structure-stamp-replace-range-end` | M8-T08 | The last date of a range. |
| `edit-structure-stamp-replace-range-middle` | M8-T08 | Between the two dates of a range. |
| `edit-structure-stamp-replace-range-start` | M8-T08 | The first date of a range. |
| `edit-structure-stamp-replace-repeater` | M8-T08 | The repeater and the warning stay. |
| `edit-structure-stamp-replace-repeater-only` | M8-T08 | The repeater stays, the caret before the closing bracket. |
| `edit-structure-stamp-replace-time` | M8-T08 | On a timestamp with a time, by one without. |
| `edit-structure-stamp-time` | M8-T08 | With a time. |
| `edit-structure-todo-before-headlines` | M8-T08 | Before the first headline there is nothing to change. |
| `edit-structure-todo-caret-afterstars` | M8-T08 | The place of the caret after a change of keyword: afterstars. |
| `edit-structure-todo-caret-aftertitle` | M8-T08 | The place of the caret after a change of keyword: aftertitle. |
| `edit-structure-todo-caret-afterword` | M8-T08 | The place of the caret after a change of keyword: afterword. |
| `edit-structure-todo-caret-attags` | M8-T08 | The place of the caret after a change of keyword: attags. |
| `edit-structure-todo-caret-beforeword` | M8-T08 | The place of the caret after a change of keyword: beforeword. |
| `edit-structure-todo-caret-blankend` | M8-T08 | The place of the caret after a change of keyword: blankend. |
| `edit-structure-todo-caret-empty` | M8-T08 | The place of the caret after a change of keyword: empty. |
| `edit-structure-todo-caret-emptylong` | M8-T08 | The place of the caret after a change of keyword: emptylong. |
| `edit-structure-todo-caret-end` | M8-T08 | The place of the caret after a change of keyword: end. |
| `edit-structure-todo-caret-intags` | M8-T08 | The place of the caret after a change of keyword: intags. |
| `edit-structure-todo-caret-nokeyword` | M8-T08 | The place of the caret after a change of keyword: nokeyword. |
| `edit-structure-todo-caret-nokeywordstars` | M8-T08 | The place of the caret after a change of keyword: nokeywordstars. |
| `edit-structure-todo-caret-priority` | M8-T08 | The place of the caret after a change of keyword: priority. |
| `edit-structure-todo-caret-remove-title` | M8-T08 | The keyword goes away; the caret at the title. |
| `edit-structure-todo-caret-remove-word` | M8-T08 | The keyword goes away; the caret in it. |
| `edit-structure-todo-caret-spaces` | M8-T08 | The place of the caret after a change of keyword: spaces. |
| `edit-structure-todo-caret-stars` | M8-T08 | The place of the caret after a change of keyword: stars. |
| `edit-structure-todo-caret-start` | M8-T08 | The place of the caret after a change of keyword: start. |
| `edit-structure-todo-caret-title` | M8-T08 | The place of the caret after a change of keyword: title. |
| `edit-structure-todo-caret-word` | M8-T08 | The place of the caret after a change of keyword: word. |
| `edit-structure-todo-caret-wordonly` | M8-T08 | The place of the caret after a change of keyword: wordonly. |
| `edit-structure-todo-closing-note` | M8-T08 | A completion that wants a note. |
| `edit-structure-todo-commented` | M8-T08 | A commented entry; the caret in the title. |
| `edit-structure-todo-commented-caret-title` | M8-T08 | A commented entry; the caret at the title. |
| `edit-structure-todo-commented-caret-word` | M8-T08 | A commented entry; the caret in the word COMMENT. |
| `edit-structure-todo-cookie` | M8-T08 | The cookie of the parent. |
| `edit-structure-todo-cookie-caret-start-of-parent` | M8-T08 | The caret in the title of an entry below a cookie that gets longer. |
| `edit-structure-todo-done-to-done` | M8-T08 | From a done state to the next one. |
| `edit-structure-todo-first-sequence-end` | M8-T08 | The first sequence does not go on to the second. |
| `edit-structure-todo-from-body` | M8-T08 | From the text of the entry; the caret stays. |
| `edit-structure-todo-from-child` | M8-T08 | Only the entry of the caret changes. |
| `edit-structure-todo-last-to-none` | M8-T08 | From the last keyword to none. |
| `edit-structure-todo-log-caret-afterproperties` | M8-T08 | The caret when a date of closing and a record are written: afterproperties. |
| `edit-structure-todo-log-caret-bodyblank` | M8-T08 | The caret when a date of closing and a record are written: bodyblank. |
| `edit-structure-todo-log-caret-bodystart` | M8-T08 | The caret when a date of closing and a record are written: bodystart. |
| `edit-structure-todo-log-caret-headlineend` | M8-T08 | The caret when a date of closing and a record are written: headlineend. |
| `edit-structure-todo-log-caret-logbook` | M8-T08 | The caret when a date of closing and a record are written: logbook. |
| `edit-structure-todo-log-caret-logbookin` | M8-T08 | The caret when a date of closing and a record are written: logbookin. |
| `edit-structure-todo-log-caret-next` | M8-T08 | The caret when a date of closing and a record are written: next. |
| `edit-structure-todo-log-caret-planning` | M8-T08 | The caret when a date of closing and a record are written: planning. |
| `edit-structure-todo-log-caret-planningend` | M8-T08 | The caret when a date of closing and a record are written: planningend. |
| `edit-structure-todo-log-caret-planningstart` | M8-T08 | The caret when a date of closing and a record are written: planningstart. |
| `edit-structure-todo-log-caret-properties` | M8-T08 | The caret when a date of closing and a record are written: properties. |
| `edit-structure-todo-next` | M8-T08 | To the next keyword. |
| `edit-structure-todo-no-done-word` | M8-T08 | A sequence without bar: the last word is the done state. |
| `edit-structure-todo-none-to-first` | M8-T08 | From no keyword to the first one of the file. |
| `edit-structure-todo-note` | M8-T08 | A change that wants a note. |
| `edit-structure-todo-note-cancelled` | M8-T08 | The same, the note cancelled. |
| `edit-structure-todo-reopen-caret-body` | M8-T08 | The caret when the date of closing goes away: body. |
| `edit-structure-todo-reopen-caret-inclosed` | M8-T08 | The caret when the date of closing goes away: inclosed. |
| `edit-structure-todo-reopen-caret-other` | M8-T08 | The caret when the date of closing goes away: other. |
| `edit-structure-todo-reopen-caret-planning` | M8-T08 | The caret when the date of closing goes away: planning. |
| `edit-structure-todo-reopen-caret-planningend` | M8-T08 | The caret when the date of closing goes away: planningend. |
| `edit-structure-todo-reopen-caret-planningstart` | M8-T08 | The caret when the date of closing goes away: planningstart. |
| `edit-structure-todo-repeat-caret-body` | M8-T08 | The caret when a repeating entry is completed: body. |
| `edit-structure-todo-repeat-caret-bodystart` | M8-T08 | The caret when a repeating entry is completed: bodystart. |
| `edit-structure-todo-repeat-caret-cookie` | M8-T08 | The caret when a repeating entry is completed: cookie. |
| `edit-structure-todo-repeat-caret-lastrepeat` | M8-T08 | The caret when a repeating entry is completed: lastrepeat. |
| `edit-structure-todo-repeat-caret-planning` | M8-T08 | The caret when a repeating entry is completed: planning. |
| `edit-structure-todo-repeat-caret-planningend` | M8-T08 | The caret when a repeating entry is completed: planningend. |
| `edit-structure-todo-repeat-caret-planningstart` | M8-T08 | The caret when a repeating entry is completed: planningstart. |
| `edit-structure-todo-repeat-caret-propertiesend` | M8-T08 | The caret when a repeating entry is completed: propertiesend. |
| `edit-structure-todo-repeat-caret-stampinbody` | M8-T08 | The caret when a repeating entry is completed: stampinbody. |
| `edit-structure-todo-repeat-caret-stampintitle` | M8-T08 | The caret when a repeating entry is completed: stampintitle. |
| `edit-structure-todo-repeat-caret-title` | M8-T08 | The caret when a repeating entry is completed: title. |
| `edit-structure-todo-repeat-caret-word` | M8-T08 | The caret when a repeating entry is completed: word. |
| `edit-structure-todo-repeat-tags` | M8-T08 | A repeating entry with tags out of their column. |
| `edit-structure-todo-second-sequence` | M8-T08 | Within the second sequence of the file. |
| `edit-structure-todo-second-sequence-end` | M8-T08 | The second sequence ends without keyword. |
| `edit-structure-todo-to-done` | M8-T08 | To the first done state, with what the settings ask for. |
| `edit-structure-todo-type` | M8-T08 | In a set of types: to the done state. |
| `edit-structure-todo-type-again` | M8-T08 | In a set of types, the same command again: to the next type. |
| `edit-structure-todo-type-again-last` | M8-T08 | In a set of types, again, from the last type. |
| `edit-structure-todo-type-last` | M8-T08 | The last word of a set of types. |
| `edit-structure-todo-type-two-done` | M8-T08 | In a set of types with two done states, from the first of them. |
| `edit-structure-todo-schedule-title` | M10-T03 | A keyword, then a scheduled date: the caret in the title. |
| `edit-structure-todo-schedule-headline-end` | M10-T03 | A keyword, then a scheduled date: the caret at the end of the headline. |
| `edit-structure-todo-schedule-last-line` | M10-T03 | A keyword, then a scheduled date: a headline that ends the file. |
| `edit-structure-todo-schedule-body-start` | M10-T03 | A keyword, then a scheduled date: the caret at the start of the text. |
| `edit-structure-todo-schedule-body` | M10-T03 | A keyword, then a scheduled date: the caret in the text. |
| `edit-structure-todo-schedule-child` | M10-T03 | A keyword, then a scheduled date: the caret in the text of a child entry. |
| `edit-structure-todo-schedule-properties` | M10-T03 | A keyword, then a scheduled date: a property drawer, the caret at its start. |
| `edit-structure-todo-schedule-properties-body` | M10-T03 | A keyword, then a scheduled date: a property drawer, the caret after it. |
| `edit-structure-todo-schedule-properties-inside` | M10-T03 | A keyword, then a scheduled date: the caret in a property drawer. |
| `edit-structure-todo-schedule-log` | M10-T03 | A keyword, then a scheduled date: a record of the change in a drawer. |
| `edit-structure-todo-schedule-log-body-start` | M10-T03 | A keyword, then a scheduled date: a record of the change, the caret at the start of the text. |
| `edit-structure-todo-schedule-log-body` | M10-T03 | A keyword, then a scheduled date: a record of the change without drawer, the caret in the text. |
| `edit-structure-todo-schedule-closed` | M10-T03 | A keyword, then a scheduled date: a closing date alone, which goes. |
| `edit-structure-todo-schedule-closed-body-start` | M10-T03 | A keyword, then a scheduled date: a closing date alone, the caret at the start of the text. |
| `edit-structure-todo-schedule-adapt-indentation` | M10-T03 | A keyword, then a scheduled date: format.adapt_indentation = true. |
| `edit-structure-todo-schedule-adapt-indentation-top-level` | M10-T03 | A keyword, then a scheduled date: format.adapt_indentation = true at the top level. |
| `edit-structure-todo-schedule-parent-cookie` | M10-T03 | A keyword, then a scheduled date: the cookie of the parent. |
| `edit-structure-toggle-blank` | M8-T08 | On a blank line nothing happens, whatever follows. |
| `edit-structure-toggle-comment` | M8-T08 | On a comment nothing happens. |
| `edit-structure-toggle-heading` | M8-T08 | A headline becomes text. |
| `edit-structure-toggle-heading-in-stars` | M8-T08 | The caret in the stars. |
| `edit-structure-toggle-heading-start` | M8-T08 | The caret at the start of the headline. |
| `edit-structure-toggle-heading-with-heading-title` | M8-T08 | A title that starts with a star and a space: the line stays a headline. |
| `edit-structure-toggle-item` | M8-T08 | A list item becomes a child of the entry. |
| `edit-structure-toggle-item-before-headlines` | M8-T08 | An item before the first headline gets one star. |
| `edit-structure-toggle-item-blank-before` | M8-T08 | A blank line before the headline above and the item: nothing is added after one item. |
| `edit-structure-toggle-item-body-line` | M8-T08 | A line of the text of an item. |
| `edit-structure-toggle-item-checked` | M8-T08 | A checked box becomes DONE. |
| `edit-structure-toggle-item-checked-keywords` | M8-T08 | The keywords are the first ones of the file. |
| `edit-structure-toggle-item-counter` | M8-T08 | An item with a counter. |
| `edit-structure-toggle-item-empty` | M8-T08 | An item without text. |
| `edit-structure-toggle-item-end` | M8-T08 | The caret at the end of an item. |
| `edit-structure-toggle-item-in-block` | M8-T08 | What looks like an item in an example block is a line of text. |
| `edit-structure-toggle-item-last-line` | M8-T08 | An item on the last line of a text without final newline. |
| `edit-structure-toggle-item-markup` | M8-T08 | Markup, a link and a timestamp in an item. |
| `edit-structure-toggle-item-nested` | M8-T08 | A nested item alone; the others stay a list. |
| `edit-structure-toggle-item-odd` | M8-T08 | An item in a file of odd levels. |
| `edit-structure-toggle-item-only` | M8-T08 | The only item of a list. |
| `edit-structure-toggle-item-partial` | M8-T08 | A box that is checked in part becomes TODO. |
| `edit-structure-toggle-item-spaces` | M8-T08 | Several blanks after the bullet and at the end of the line. |
| `edit-structure-toggle-item-start` | M8-T08 | An item, the caret at the start of its line. |
| `edit-structure-toggle-item-term` | M8-T08 | An item with a term. |
| `edit-structure-toggle-item-text-bigterm` | M8-T08 | An item with a text that Org may write in another way: bigterm. |
| `edit-structure-toggle-item-text-blockstart` | M8-T08 | An item with a text that Org may write in another way: blockstart. |
| `edit-structure-toggle-item-text-boxonly` | M8-T08 | An item with a text that Org may write in another way: boxonly. |
| `edit-structure-toggle-item-text-boxspaces` | M8-T08 | An item with a text that Org may write in another way: boxspaces. |
| `edit-structure-toggle-item-text-call` | M8-T08 | An item with a text that Org may write in another way: call. |
| `edit-structure-toggle-item-text-cite` | M8-T08 | An item with a text that Org may write in another way: cite. |
| `edit-structure-toggle-item-text-clock` | M8-T08 | An item with a text that Org may write in another way: clock. |
| `edit-structure-toggle-item-text-dateonly` | M8-T08 | An item with a text that Org may write in another way: dateonly. |
| `edit-structure-toggle-item-text-diary` | M8-T08 | An item with a text that Org may write in another way: diary. |
| `edit-structure-toggle-item-text-inlinesrc` | M8-T08 | An item with a text that Org may write in another way: inlinesrc. |
| `edit-structure-toggle-item-text-latexenv` | M8-T08 | An item with a text that Org may write in another way: latexenv. |
| `edit-structure-toggle-item-text-linkspaces` | M8-T08 | An item with a text that Org may write in another way: linkspaces. |
| `edit-structure-toggle-item-text-macrospaces` | M8-T08 | An item with a text that Org may write in another way: macrospaces. |
| `edit-structure-toggle-item-text-nested` | M8-T08 | An item with a text that Org may write in another way: nested. |
| `edit-structure-toggle-item-text-num` | M8-T08 | An item with a text that Org may write in another way: num. |
| `edit-structure-toggle-item-text-planning` | M8-T08 | An item with a text that Org may write in another way: planning. |
| `edit-structure-toggle-item-text-snippet` | M8-T08 | An item with a text that Org may write in another way: snippet. |
| `edit-structure-toggle-item-text-termbox` | M8-T08 | An item with a text that Org may write in another way: termbox. |
| `edit-structure-toggle-item-text-termonly` | M8-T08 | An item with a text that Org may write in another way: termonly. |
| `edit-structure-toggle-item-text-termspaces` | M8-T08 | An item with a text that Org may write in another way: termspaces. |
| `edit-structure-toggle-item-text-timestamp` | M8-T08 | An item with a text that Org may write in another way: timestamp. |
| `edit-structure-toggle-item-unchecked` | M8-T08 | An empty checkbox becomes TODO. |
| `edit-structure-toggle-item-with-body` | M8-T08 | The text below the item stays as it is, indented. |
| `edit-structure-toggle-item-with-children` | M8-T08 | The items below it stay a list, indented as they are. |
| `edit-structure-toggle-last-line` | M8-T08 | The last line of a text without final newline. |
| `edit-structure-toggle-planning` | M8-T08 | The planning line. |
| `edit-structure-toggle-region-blank-start` | M8-T08 | A selection that starts with a blank line. |
| `edit-structure-toggle-region-heading-in-line` | M8-T08 | A selection that starts inside a headline. |
| `edit-structure-toggle-region-headings` | M8-T08 | Headlines of a selection become text, the rest stays. |
| `edit-structure-toggle-region-items` | M8-T08 | Items of a selection, a nested one and boxes. |
| `edit-structure-toggle-region-items-before-headlines` | M8-T08 | Items of a selection before the first headline. |
| `edit-structure-toggle-region-items-blank` | M8-T08 | With a blank line above the headline, the items are set apart. |
| `edit-structure-toggle-region-items-blank-always` | M8-T08 | With a blank line wanted before new entries. |
| `edit-structure-toggle-region-items-blank-always-flat` | M8-T08 | With a blank line wanted before new entries, items of one depth. |
| `edit-structure-toggle-region-items-body` | M8-T08 | Items of a selection with text below them. |
| `edit-structure-toggle-region-items-caret-first` | M8-T08 | The selection made upwards. |
| `edit-structure-toggle-region-items-deep` | M8-T08 | Items at four depths. |
| `edit-structure-toggle-region-items-line-start` | M8-T08 | A selection of items that ends at the start of an item. |
| `edit-structure-toggle-region-items-odd` | M8-T08 | Items of a selection in a file of odd levels. |
| `edit-structure-toggle-region-items-part` | M8-T08 | The first items of a list, from inside a line to inside another. |
| `edit-structure-toggle-region-items-spaced` | M8-T08 | Items with a blank line between them. |
| `edit-structure-toggle-region-items-spaced-nested` | M8-T08 | Items with blank lines between them, at two depths. |
| `edit-structure-toggle-region-items-texts` | M8-T08 | What items keep when they become headlines. |
| `edit-structure-toggle-region-items-trailing-blank` | M8-T08 | Blank lines after the items stay. |
| `edit-structure-toggle-region-items-two-lists` | M8-T08 | Two lists in a selection. |
| `edit-structure-toggle-region-nested-only` | M8-T08 | Nested items without the one above them. |
| `edit-structure-toggle-region-text` | M8-T08 | Every line of text of a selection becomes a headline, blank ones stay. |
| `edit-structure-toggle-region-text-end-at-line-start` | M8-T08 | A selection that ends at the start of a line does not take that line. |
| `edit-structure-toggle-region-text-with-items` | M8-T08 | Items and headlines in a selection that starts with text stay. |
| `edit-structure-toggle-table-row` | M8-T08 | A row of a table is a line like another. |
| `edit-structure-toggle-text` | M8-T08 | A line of text becomes a child of its entry. |
| `edit-structure-toggle-text-before-headlines` | M8-T08 | Text before the first headline gets one star. |
| `edit-structure-toggle-text-before-letter` | M8-T08 | The caret after the indentation, before the first letter. |
| `edit-structure-toggle-text-end` | M8-T08 | The caret at the end of the line. |
| `edit-structure-toggle-text-first-letter` | M8-T08 | The caret after the first letter, which Emacs writes again. |
| `edit-structure-toggle-text-in-block` | M8-T08 | A line in an example block. |
| `edit-structure-toggle-text-indented` | M8-T08 | The indentation goes away; the caret in it. |
| `edit-structure-toggle-text-indented-later` | M8-T08 | The indentation goes away; the caret in the words. |
| `edit-structure-toggle-text-line-start` | M8-T08 | The caret at the start of the line. |
| `edit-structure-toggle-text-odd` | M8-T08 | In a file of odd levels the line gets two stars more. |
| `edit-table-align` | M8-T10 | org-table-align: Columns as wide as their widest cell, numbers to the right, the rule redrawn; the caret goes to the start of its cell. |
| `edit-table-align-aligned` | M8-T10 | org-table-align: A table that is aligned: only the caret moves. |
| `edit-table-align-indented` | M8-T10 | org-table-align: Every line gets the indentation of the first one. |
| `edit-table-align-numbers` | M8-T10 | org-table-align: What counts as a number: exponents, times, percentages, other bases, nan and inf in any case; no comma, no unit. |
| `edit-table-align-numbers-half` | M8-T10 | org-table-align: A column is of numbers from one half of the cells that are not empty. |
| `edit-table-align-cookies` | M8-T10 | org-table-align: Cookies <l>, <c> and <r>, with a width too, win over the numbers; an odd space of a centered cell goes after it. |
| `edit-table-align-cookies-capital` | M8-T10 | org-table-align: A cookie in capitals is found and not understood: left. |
| `edit-table-align-cookies-two` | M8-T10 | org-table-align: The first cookie of a column counts, wherever it stands. |
| `edit-table-align-cookies-width` | M8-T10 | org-table-align: A width alone does not shorten the text, and is a cell without number. |
| `edit-table-align-uneven` | M8-T10 | org-table-align: Rows with fewer cells are completed. |
| `edit-table-align-empty-cells` | M8-T10 | org-table-align: Cells without even a space. |
| `edit-table-align-bar` | M8-T10 | org-table-align: A bar alone is a row without cell: a second bar, no more. |
| `edit-table-align-rules` | M8-T10 | org-table-align: A table without row: one column of width one for each cross of the first line. |
| `edit-table-align-rule-text` | M8-T10 | org-table-align: A row that starts with \|- is a rule: Emacs loses the text in it. |
| `edit-table-align-wide` | M8-T10 | org-table-align: Characters of two columns. |
| `edit-table-align-marks` | M8-T10 | org-table-align: Marks joined to the letter before them take no column: Latin, Chinese, Hebrew, Thai, Arabic. |
| `edit-table-align-marks-script` | M8-T10 | org-table-align: Marks of other scripts. |
| `edit-table-align-marks-first` | M8-T10 | org-table-align: A mark at the start of a cell takes a column. |
| `edit-table-align-emoji` | M8-T10 | org-table-align: A sequence that shows one emoji takes two columns, a key one, a heart without selector one. |
| `edit-table-align-tabs` | M8-T10 | org-table-align: A tab inside a cell goes to the next multiple of eight from the start of the cell; around it, it goes away. |
| `edit-table-align-links` | M8-T10 | org-table-align: The hidden part of a link takes no column. |
| `edit-table-align-links-in-code` | M8-T10 | org-table-align: In code and in another link nothing is hidden. |
| `edit-table-align-link-plain` | M8-T10 | org-table-align: A bracket link stuck to a plain one. |
| `edit-table-align-link-across` | M8-T10 | org-table-align: A link with a bar in its description: its hidden parts are in two cells. |
| `edit-table-align-link-lines` | M8-T10 | org-table-align: A link that is not closed takes the one of the next line, which stays visible. |
| `edit-table-align-control-characters` | M8-T10 | org-table-align: A control character takes two columns, one from U+0080 to U+009F four. |
| `edit-table-align-format-characters` | M8-T10 | org-table-align: Characters that control the format take one column, but for a non-joiner in an Arabic word. |
| `edit-table-align-unassigned` | M8-T10 | org-table-align: A character that Unicode does not have is shown by its number. |
| `edit-table-align-formulas` | M8-T10 | org-table-align: The lines of formulas stay as they are. |
| `edit-table-align-formula-cells` | M8-T10 | org-table-align: A formula in a cell is text. |
| `edit-table-align-no-final-newline` | M8-T10 | org-table-align: The last line has no newline. |
| `edit-table-align-crlf` | M8-T10 | org-table-align: CRLF line endings. |
| `edit-table-align-mixed-endings` | M8-T10 | org-table-align: With both kinds of line endings, the carriage return is text for Emacs. |
| `edit-table-align-before-first-bar` | M8-T10 | org-table-align: The caret before the first bar goes to the start of the line. |
| `edit-table-align-after-last-bar` | M8-T10 | org-table-align: The caret after the last bar stays there. |
| `edit-table-align-on-rule` | M8-T10 | org-table-align: On a rule the caret goes after the last bar, since the crosses count as columns and are not found again. |
| `edit-table-align-on-rule-first` | M8-T10 | org-table-align: In the first column of a rule. |
| `edit-table-align-in-quote` | M8-T10 | org-table-align: A table in a drawer; the one of the next block is another table. |
| `edit-table-align-byte-order-mark` | M8-T10 | org-table-align: A byte order mark is kept. |
| `edit-table-next` | M8-T10 | org-table-next-field: The next cell of the row; the table is aligned. |
| `edit-table-next-cycle` | M8-T10 | org-cycle: The Tab key of Org does the same. |
| `edit-table-next-end-of-row` | M8-T10 | org-table-next-field: From the last cell to the next row. |
| `edit-table-next-last-cell` | M8-T10 | org-table-next-field: A new row after the last cell. |
| `edit-table-next-over-rule` | M8-T10 | org-table-next-field: Rules are jumped over. |
| `edit-table-next-before-last-rule` | M8-T10 | org-table-next-field: A new row before the rule that ends the table. |
| `edit-table-next-before-last-rules` | M8-T10 | org-table-next-field: A new row before the rules that end the table. |
| `edit-table-next-on-rule` | M8-T10 | org-table-next-field: From a rule to the first cell below. |
| `edit-table-next-on-last-rule` | M8-T10 | org-table-next-field: From the rule that ends the table to a new row. |
| `edit-table-next-on-rule-before-rule` | M8-T10 | org-table-next-field: From a rule followed by the last one: a new row between them. |
| `edit-table-next-start-rule` | M8-T10 | org-table-next-field: The start of a table: \|- and Tab draw the rule and add a row. |
| `edit-table-next-start-rule-alone` | M8-T10 | org-table-next-field: The same without a row above. |
| `edit-table-next-start-row` | M8-T10 | org-table-next-field: The start of a table: \|a\|b and Tab. |
| `edit-table-next-start-bar` | M8-T10 | org-table-next-field: The start of a table: \| and Tab. |
| `edit-table-next-start-bar-after-rows` | M8-T10 | org-table-next-field: A bar alone below a row, and Tab. |
| `edit-table-next-no-final-newline` | M8-T10 | org-table-next-field: A new row after a last line without newline. |
| `edit-table-next-crlf` | M8-T10 | org-table-next-field: A new row in a file with CRLF line endings. |
| `edit-table-next-before-first-bar` | M8-T10 | org-table-next-field: From the indentation to the first cell. |
| `edit-table-next-after-last-bar` | M8-T10 | org-table-next-field: From after the last bar to the next row. |
| `edit-table-next-negative-number` | M8-T10 | org-table-next-field: A cell that starts with a hyphen is no rule. |
| `edit-table-next-formulas` | M8-T10 | org-table-next-field: A formula line: nothing is computed. |
| `edit-table-next-formulas-last-cell` | M8-T10 | org-table-next-field: A new last row does not change the references to the others. |
| `edit-table-next-formulas-before-rule` | M8-T10 | org-table-next-field: The same before the rule that ends the table. |
| `edit-table-next-formula-cell` | M8-T10 | org-table-next-field: A formula typed in a cell: Emacs computes it and writes it below the table. |
| `edit-table-next-marked-row` | M8-T10 | org-table-next-field: Emacs computes a row marked with #. |
| `edit-table-next-marked-row-new` | M8-T10 | org-table-next-field: A new row takes over the mark # of the row above. |
| `edit-table-next-indented` | M8-T10 | org-table-next-field: A new row is indented as the others. |
| `edit-table-next-empty-cell` | M8-T10 | org-table-next-field: A cell without a space is jumped over: Emacs steps out of it when it looks for a formula. |
| `edit-table-next-table-el` | M8-T10 | org-cycle: A table of table.el: the Tab key of Org does nothing. |
| `edit-table-previous` | M8-T10 | org-table-previous-field: The cell before; the table is aligned. |
| `edit-table-previous-row` | M8-T10 | org-table-previous-field: From the first cell of a row to the last of the row above. |
| `edit-table-previous-over-rule` | M8-T10 | org-table-previous-field: Over a rule. |
| `edit-table-previous-first-cell` | M8-T10 | org-table-previous-field: In the first cell the table is aligned, then Emacs says that there is no cell before. |
| `edit-table-previous-first-rule` | M8-T10 | org-table-previous-field: On a rule at the start of the table. |
| `edit-table-previous-below-first-rule` | M8-T10 | org-table-previous-field: In the first cell below a rule at the start of the table. |
| `edit-table-previous-on-rule` | M8-T10 | org-table-previous-field: From a rule to the last cell above. |
| `edit-table-previous-after-last-bar` | M8-T10 | org-table-previous-field: From after the last bar to the last cell. |
| `edit-table-previous-formulas` | M8-T10 | org-table-previous-field: A formula line stays. |
| `edit-table-next-row` | M8-T10 | org-table-next-row: The cell below. |
| `edit-table-next-row-return` | M8-T10 | org-return: The Enter key of Org does the same. |
| `edit-table-next-row-return-after-last-bar` | M8-T10 | org-return: At the end of a line the Enter key starts a line, as elsewhere. |
| `edit-table-next-row-return-before-first-bar` | M8-T10 | org-return: The same before the first bar. |
| `edit-table-next-row-last` | M8-T10 | org-table-next-row: A new row after the last one. |
| `edit-table-next-row-before-rule` | M8-T10 | org-table-next-row: A new row before a rule. |
| `edit-table-next-row-on-rule` | M8-T10 | org-table-next-row: From a rule to the row below, in the same column. |
| `edit-table-next-row-on-rule-before-rule` | M8-T10 | org-table-next-row: From a rule to a new row before the next one. |
| `edit-table-next-row-empty-cell` | M8-T10 | org-table-next-row: From a cell without a space Emacs goes below the next one. |
| `edit-table-next-row-short` | M8-T10 | org-table-next-row: The row below has no such cell before it is aligned. |
| `edit-table-next-row-no-final-newline` | M8-T10 | org-table-next-row: A new row after a last line without newline. |
| `edit-table-next-row-formulas` | M8-T10 | org-table-next-row: A new last row does not change the references. |
| `edit-table-next-row-formulas-before-rule` | M8-T10 | org-table-next-row: A new row before a rule: Emacs shifts the references to the rows below. |
| `edit-table-next-row-formulas-before-last-rule` | M8-T10 | org-table-next-row: A new last row before the rule that ends the table: no reference changes. |
| `edit-table-next-row-formulas-on-rule` | M8-T10 | org-table-next-row: From a rule to a new row before the next one: Emacs shifts the references to the rows below. |
| `edit-table-insert-row` | M8-T10 | org-table-insert-row: An empty row above, the caret in its first cell. |
| `edit-table-insert-row-unaligned` | M8-T10 | org-table-insert-row: The table is aligned first and after. |
| `edit-table-insert-row-first` | M8-T10 | org-table-insert-row: Above the first row. |
| `edit-table-insert-row-on-rule` | M8-T10 | org-table-insert-row: Above a rule. |
| `edit-table-insert-row-marked` | M8-T10 | org-table-insert-row: The mark # of the row is taken over. |
| `edit-table-insert-row-tabs` | M8-T10 | org-table-insert-row: Tabs, links and wide characters. |
| `edit-table-insert-row-no-final-newline` | M8-T10 | org-table-insert-row: The last line has no newline. |
| `edit-table-insert-row-formulas` | M8-T10 | org-table-insert-row: Emacs shifts the references of the formulas. |
| `edit-table-delete-row` | M8-T10 | org-table-kill-row: The row goes; the caret stays in its column. |
| `edit-table-delete-row-last` | M8-T10 | org-table-kill-row: From the last row the caret goes to the one before. |
| `edit-table-delete-row-rule` | M8-T10 | org-table-kill-row: A rule goes in the same way. |
| `edit-table-delete-row-only` | M8-T10 | org-table-kill-row: The only row: the caret goes to the line above. |
| `edit-table-delete-row-only-first` | M8-T10 | org-table-kill-row: The only row, at the start of the file. |
| `edit-table-delete-row-wide` | M8-T10 | org-table-kill-row: The caret keeps the column that is shown. |
| `edit-table-delete-row-to-link` | M8-T10 | org-table-kill-row: The caret goes after the hidden part of a link, not before it. |
| `edit-table-delete-row-in-wide` | M8-T10 | org-table-kill-row: The caret goes after a character of two columns that starts before its column. |
| `edit-table-delete-row-no-final-newline` | M8-T10 | org-table-kill-row: The last line has no newline. |
| `edit-table-delete-row-formulas` | M8-T10 | org-table-kill-row: Emacs looks for the references to the row; here there is none. |
| `edit-table-delete-row-formulas-reference` | M8-T10 | org-table-kill-row: Emacs shifts the references to the rows below. |
| `edit-table-delete-row-formulas-rule` | M8-T10 | org-table-kill-row: Without a rule the references stay. |
| `edit-table-move-row-up` | M8-T10 | org-table-move-row-up: The row changes places with the one above. |
| `edit-table-move-row-up-over-rule` | M8-T10 | org-table-move-row-up: With a rule. |
| `edit-table-move-row-up-first` | M8-T10 | org-table-move-row-up: The first row stays. |
| `edit-table-move-row-down` | M8-T10 | org-table-move-row-down: The row changes places with the one below. |
| `edit-table-move-row-down-last` | M8-T10 | org-table-move-row-down: The last row stays. |
| `edit-table-move-row-down-end-of-file` | M8-T10 | org-table-move-row-down: The last row at the end of the file. |
| `edit-table-move-row-down-unaligned` | M8-T10 | org-table-move-row-down: The lines are not aligned. |
| `edit-table-move-row-down-rule` | M8-T10 | org-table-move-row-down: A rule moves in the same way. |
| `edit-table-move-row-down-no-final-newline` | M8-T10 | org-table-move-row-down: The last line has no newline. |
| `edit-table-move-row-down-crlf` | M8-T10 | org-table-move-row-down: CRLF line endings. |
| `edit-table-move-row-down-formulas` | M8-T10 | org-table-move-row-down: Emacs exchanges the references to the two rows. |
| `edit-table-move-row-up-formulas` | M8-T10 | org-table-move-row-up: The same upwards. |
| `edit-table-move-row-down-formulas-rule` | M8-T10 | org-table-move-row-down: Over a rule the references stay. |
| `edit-table-insert-rule` | M8-T10 | org-table-insert-hline: A rule below; the caret stays. |
| `edit-table-insert-rule-minus` | M8-T10 | org-ctrl-c-minus: The keys C-c - do the same. |
| `edit-table-insert-rule-last` | M8-T10 | org-table-insert-hline: Below the last row. |
| `edit-table-insert-rule-on-rule` | M8-T10 | org-table-insert-hline: Below a rule. |
| `edit-table-insert-rule-unclosed` | M8-T10 | org-table-insert-hline: Without a bar at the end of the row the table is aligned. |
| `edit-table-insert-rule-unaligned` | M8-T10 | org-table-insert-hline: Otherwise it is not: the rule is as wide as the row. |
| `edit-table-insert-rule-empty-cells` | M8-T10 | org-table-insert-hline: A cell without a space stays so in the rule. |
| `edit-table-insert-rule-only-empty-cells` | M8-T10 | org-table-insert-hline: A row of cells without a space gives another one, no rule. |
| `edit-table-insert-rule-indented` | M8-T10 | org-table-insert-hline: The rule is indented as the row. |
| `edit-table-insert-rule-no-final-newline` | M8-T10 | org-table-insert-hline: The last line has no newline: Emacs writes the rule at the end of the row. |
| `edit-table-insert-rule-wide` | M8-T10 | org-table-insert-hline: As wide as the text shown; the caret in a link. |
| `edit-table-insert-rule-formulas` | M8-T10 | org-table-insert-hline: The references stay. |
| `edit-table-rule-and-move` | M8-T10 | org-table-hline-and-move: A rule below and the first cell after it. |
| `edit-table-rule-and-move-return` | M8-T10 | org-ctrl-c-ret: The keys C-c RET do the same. |
| `edit-table-rule-and-move-last` | M8-T10 | org-table-hline-and-move: After the last row a new one. |
| `edit-table-rule-and-move-before-rule` | M8-T10 | org-table-hline-and-move: Before a rule a new row between the two. |
| `edit-table-rule-and-move-no-final-newline` | M8-T10 | org-table-hline-and-move: The last line has no newline: Emacs writes the rule at the end of the row, then fails. |
| `edit-table-rule-and-move-empty-cell` | M8-T10 | org-table-hline-and-move: From a cell without a space. |
| `edit-table-rule-and-move-formulas` | M8-T10 | org-table-hline-and-move: Between two rows the references stay. |
| `edit-table-rule-and-move-formulas-last` | M8-T10 | org-table-hline-and-move: With a new row after the last one. |
| `edit-table-insert-column` | M8-T10 | org-table-insert-column: An empty column takes the place of the one of the caret. |
| `edit-table-insert-column-first` | M8-T10 | org-table-insert-column: Before the first one. |
| `edit-table-insert-column-before-first-bar` | M8-T10 | org-table-insert-column: From the indentation: before the first one. |
| `edit-table-insert-column-after-last-bar` | M8-T10 | org-table-insert-column: From after the last bar: a new last column. |
| `edit-table-insert-column-on-rule` | M8-T10 | org-table-insert-column: From a rule: the column of the row below. |
| `edit-table-insert-column-on-rule-unaligned` | M8-T10 | org-table-insert-column: From a rule that is wider than the rows. |
| `edit-table-insert-column-on-last-rule` | M8-T10 | org-table-insert-column: From a rule without row below, only the caret moves. |
| `edit-table-insert-column-uneven` | M8-T10 | org-table-insert-column: Rows with fewer cells and with cells without a space. |
| `edit-table-insert-column-unclosed` | M8-T10 | org-table-insert-column: A row without a bar at the end, too short for the column. |
| `edit-table-insert-column-bar` | M8-T10 | org-table-insert-column: A bar alone. |
| `edit-table-insert-column-no-final-newline` | M8-T10 | org-table-insert-column: The last line has no newline. |
| `edit-table-insert-column-formulas` | M8-T10 | org-table-insert-column: Emacs shifts the references to the columns. |
| `edit-table-delete-column` | M8-T10 | org-table-delete-column: The column goes; the caret is in the one that takes its place. |
| `edit-table-delete-column-last` | M8-T10 | org-table-delete-column: The last column. |
| `edit-table-delete-column-after-last-bar` | M8-T10 | org-table-delete-column: From after the last bar: the last column. |
| `edit-table-delete-column-only` | M8-T10 | org-table-delete-column: The only column: rows without cell stay. |
| `edit-table-delete-column-before-first-bar` | M8-T10 | org-table-delete-column: Before the first bar. |
| `edit-table-delete-column-on-rule` | M8-T10 | org-table-delete-column: From a rule: the column of the row below. |
| `edit-table-delete-column-short-row` | M8-T10 | org-table-delete-column: A row that does not have the column. |
| `edit-table-delete-column-empty-cell` | M8-T10 | org-table-delete-column: A cell without a space: Emacs leaves it, and what follows goes to the wrong column. |
| `edit-table-delete-column-unclosed-row` | M8-T10 | org-table-delete-column: A last cell without a bar: Emacs leaves it. |
| `edit-table-delete-column-unclosed-end` | M8-T10 | org-table-delete-column: At the end of a row without a last bar Emacs deletes the column before. |
| `edit-table-delete-column-formulas` | M8-T10 | org-table-delete-column: Emacs shifts the references to the columns. |
| `edit-table-move-column-left` | M8-T10 | org-table-move-column-left: The column changes places with the one before; the caret goes with it. |
| `edit-table-move-column-left-first` | M8-T10 | org-table-move-column-left: The first column stays. |
| `edit-table-move-column-right` | M8-T10 | org-table-move-column-right: The column changes places with the next one; the caret goes with it. |
| `edit-table-move-column-right-last` | M8-T10 | org-table-move-column-right: The last column stays. |
| `edit-table-move-column-right-after-last-bar` | M8-T10 | org-table-move-column-right: After the last bar. |
| `edit-table-move-column-right-on-rule` | M8-T10 | org-table-move-column-right: From a rule: the column of the row below. |
| `edit-table-move-column-right-short-row` | M8-T10 | org-table-move-column-right: A row that does not have the second column: Emacs leaves its cell where it is. |
| `edit-table-move-column-right-empty-cell` | M8-T10 | org-table-move-column-right: A cell without a space: Emacs moves nothing in its row. |
| `edit-table-move-column-left-unclosed-row` | M8-T10 | org-table-move-column-left: A last cell without a bar: Emacs moves nothing in its row. |
| `edit-table-move-column-left-formulas` | M8-T10 | org-table-move-column-left: Emacs exchanges the references to the two columns. |
| `edit-table-move-column-right-formulas` | M8-T10 | org-table-move-column-right: The same to the right. |
| `edit-table-insert-column-unclosed-aligned-first` | M8-T10 | org-table-insert-column: The same after org-table-align: every row has the column. |
| `edit-table-delete-column-empty-cell-aligned-first` | M8-T10 | org-table-delete-column: The same after org-table-align: every row has the column. |
| `edit-table-delete-column-unclosed-row-aligned-first` | M8-T10 | org-table-delete-column: The same after org-table-align: every row has the column. |
| `edit-table-move-column-left-unclosed-row-aligned-first` | M8-T10 | org-table-move-column-left: The same after org-table-align: every row has the column. |
| `edit-table-move-column-right-empty-cell-aligned-first` | M8-T10 | org-table-move-column-right: The same after org-table-align: every row has the column. |
| `edit-table-move-column-right-short-row-aligned-first` | M8-T10 | org-table-move-column-right: The same after org-table-align: every row has the column. |
| `edit-list-insert-end` | M8-T09 | org-meta-return: M-RET at the end of an item: a new one after it. |
| `edit-list-insert-end-last` | M8-T09 | org-meta-return: The same after the last item. |
| `edit-list-insert-middle` | M8-T09 | org-meta-return: In the text, what follows the caret goes to the new item. |
| `edit-list-insert-middle-spaces` | M8-T09 | org-meta-return: The blanks around the caret go away. |
| `edit-list-insert-start` | M8-T09 | org-meta-return: On the bullet: the new item goes before. |
| `edit-list-insert-after-bullet` | M8-T09 | org-meta-return: Directly after the bullet: the new item goes before. |
| `edit-list-insert-after-box` | M8-T09 | org-meta-return: Directly after the box: the new item goes before. |
| `edit-list-insert-ordered` | M8-T09 | org-meta-return: The items after the new one are numbered again. |
| `edit-list-insert-ordered-ten` | M8-T09 | org-meta-return: The number gets longer: the text of the item moves with it. |
| `edit-list-insert-ordered-nine` | M8-T09 | org-meta-return: The item that becomes the tenth: its text and its child move. |
| `edit-list-insert-counter` | M8-T09 | org-meta-return: An item with a counter is split. |
| `edit-list-insert-counter-before` | M8-T09 | org-meta-return: Before an item with a counter, whose number stays. |
| `edit-list-insert-box-plain` | M8-T09 | org-meta-return: M-RET in an item with a box: the new item has none. |
| `edit-list-insert-box` | M8-T09 | org-insert-todo-heading: M-S-RET: the new item has an empty box. |
| `edit-list-insert-box-split` | M8-T09 | org-insert-todo-heading: M-S-RET in the text. |
| `edit-list-insert-box-cookies` | M8-T09 | org-insert-todo-heading: M-S-RET: the box above and the cookies follow. |
| `edit-list-insert-box-without` | M8-T09 | org-insert-todo-heading: M-S-RET in a list without boxes. |
| `edit-list-insert-description` | M8-T09 | org-meta-return: A list of terms: the new item waits for its term. |
| `edit-list-insert-description-split` | M8-T09 | org-meta-return: The text after the caret follows the new term. |
| `edit-list-insert-description-term` | M8-T09 | org-meta-return: In the term: the new item goes before. |
| `edit-list-insert-description-box` | M8-T09 | org-insert-todo-heading: M-S-RET in a list of terms. |
| `edit-list-insert-ordered-term` | M8-T09 | org-meta-return: An ordered item has no term: the text is split. |
| `edit-list-insert-ordered-term-before` | M8-T09 | org-meta-return: On the text that looks like a term. |
| `edit-list-insert-second-not-term` | M8-T09 | org-meta-return: The first item says whether the list has terms. |
| `edit-list-insert-child` | M8-T09 | org-meta-return: In a nested item. |
| `edit-list-insert-child-offset` | M8-T09 | org-meta-return: In a nested item, with list_indent_offset = 2. |
| `edit-list-insert-parent-end` | M8-T09 | org-meta-return: At the end of the first line of an item with children, which go to the new one. |
| `edit-list-insert-parent-end-offset` | M8-T09 | org-meta-return: At the end of the first line of an item with children, which go to the new one, with list_indent_offset = 2. |
| `edit-list-insert-parent-split` | M8-T09 | org-meta-return: The text after the caret, the body and the children go to the new item. |
| `edit-list-insert-parent-split-offset` | M8-T09 | org-meta-return: The text after the caret, the body and the children go to the new item, with list_indent_offset = 2. |
| `edit-list-insert-parent-start` | M8-T09 | org-meta-return: Before an item with children. |
| `edit-list-insert-continuation` | M8-T09 | org-meta-return: On a line of the body of an item. |
| `edit-list-insert-continuation-start` | M8-T09 | org-meta-return: At the start of a line of the body. |
| `edit-list-insert-after-children` | M8-T09 | org-meta-return: On the text after the children of an item. |
| `edit-list-insert-blank-between` | M8-T09 | org-meta-return: Items with blank lines between them. |
| `edit-list-insert-blank-last` | M8-T09 | org-meta-return: The same after the last one. |
| `edit-list-insert-blank-inside` | M8-T09 | org-meta-return: A single item with a blank line in it. |
| `edit-list-insert-blank-always` | M8-T09 | org-meta-return: blank_before_new_entry = always. |
| `edit-list-insert-blank-line-after` | M8-T09 | org-meta-return: On the blank line after the list. |
| `edit-list-insert-blank-line-end` | M8-T09 | org-meta-return: On the blank line at the end of the entry. |
| `edit-list-insert-blank-line-last-one-space` | M8-T09 | org-meta-return: One space on the last line, which has no newline. |
| `edit-list-insert-blank-line-last-one-space-newline` | M8-T09 | org-meta-return: One space on the last line, which has a newline. |
| `edit-list-insert-blank-line-last-one-space-start` | M8-T09 | org-meta-return: The same without a newline, the caret before the space. |
| `edit-list-insert-blank-line-last-spaces` | M8-T09 | org-meta-return: Three spaces on the last line, which has no newline. |
| `edit-list-insert-blank-line-last-spaces-newline` | M8-T09 | org-meta-return: Three spaces on the last line, which has a newline. |
| `edit-list-insert-blank-line-last-spaces-inside` | M8-T09 | org-meta-return: The same without a newline, the caret between the spaces. |
| `edit-list-insert-blank-line-last-tab` | M8-T09 | org-meta-return: A tab on the last line, which has no newline. |
| `edit-list-insert-blank-line-last-tab-newline` | M8-T09 | org-meta-return: A tab on the last line, which has a newline. |
| `edit-list-insert-blank-line-last-line-above` | M8-T09 | org-meta-return: A blank line and a space, without a newline. |
| `edit-list-insert-blank-line-last-line-above-newline` | M8-T09 | org-meta-return: A blank line and a space, with a newline. |
| `edit-list-insert-blank-line-last-on-line-above` | M8-T09 | org-meta-return: On the blank line above the last one, which has no newline. |
| `edit-list-insert-blank-line-last-numbers` | M8-T09 | org-meta-return: Numbered items, without a newline. |
| `edit-list-insert-blank-line-last-term` | M8-T09 | org-meta-return: A description list, without a newline. |
| `edit-list-insert-drawer-end` | M8-T09 | org-meta-return: On the line that ends the drawer around the list, below a line like the start of another drawer: Emacs deletes text, then fails. |
| `edit-list-insert-drawer-end-last` | M8-T09 | org-meta-return: The same on the last line, which has no newline. |
| `edit-list-insert-byte-order-mark` | M8-T09 | org-meta-return: The first line, after a byte order mark: the text after the caret goes to the new item. |
| `edit-list-insert-byte-order-mark-start` | M8-T09 | org-meta-return: At the start of the first line, after a byte order mark. |
| `edit-list-insert-byte-order-mark-cookie` | M8-T09 | org-insert-todo-heading: The cookie of a headline after a byte order mark. |
| `edit-list-insert-blank-line-last-empty` | M8-T09 | org-meta-return: An item without text, without a newline. |
| `edit-list-insert-blank-line-last-empty-newline` | M8-T09 | org-meta-return: An item without text, with a newline. |
| `edit-list-insert-blank-line-last-child` | M8-T09 | org-meta-return: Under a child, without a newline. |
| `edit-list-insert-blank-line-last-child-newline` | M8-T09 | org-meta-return: Under a child, with a newline. |
| `edit-list-insert-blank-line-last-child-deep` | M8-T09 | org-meta-return: Under a child, more blanks than its text, without a newline. |
| `edit-list-insert-blank-line-last-apart` | M8-T09 | org-meta-return: Items with a blank line between them, without a newline. |
| `edit-list-insert-blank-line-last-no-blanks` | M8-T09 | org-meta-return: The empty line at the end of the file. |
| `edit-list-insert-blank-line-last-box` | M8-T09 | org-insert-todo-heading: With a box, one space, without a newline. |
| `edit-list-insert-blank-line-last-box-newline` | M8-T09 | org-insert-todo-heading: With a box, one space, with a newline. |
| `edit-list-insert-blank-line-last-box-spaces` | M8-T09 | org-insert-todo-heading: With a box, three spaces, without a newline. |
| `edit-list-insert-blank-line-last-box-tab` | M8-T09 | org-insert-todo-heading: With a box, a tab, without a newline. |
| `edit-list-insert-blank-line-last-box-cookie` | M8-T09 | org-insert-todo-heading: With a box and a cookie above, without a newline. |
| `edit-list-insert-blank-line-between` | M8-T09 | org-meta-return: On a blank line between two items. |
| `edit-list-insert-tabs` | M8-T09 | org-meta-return: At eight columns, Emacs indents with a tab. |
| `edit-list-insert-tab-kept` | M8-T09 | org-meta-return: An item that is indented by a tab. |
| `edit-list-insert-empty` | M8-T09 | org-meta-return: In an item without text: another one, before it. |
| `edit-list-insert-empty-no-space` | M8-T09 | org-meta-return: In an item that is a bullet alone. |
| `edit-list-insert-empty-box` | M8-T09 | org-insert-todo-heading: M-S-RET in an item with a box alone. |
| `edit-list-insert-repairs` | M8-T09 | org-meta-return: The whole list is repaired at the same time. |
| `edit-list-insert-fixes-box` | M8-T09 | org-meta-return: A wrong box above others is corrected. |
| `edit-list-insert-bullet-spaces` | M8-T09 | org-meta-return: Several spaces after the bullets become one. |
| `edit-list-insert-star` | M8-T09 | org-meta-return: A list with stars. |
| `edit-list-insert-quote` | M8-T09 | org-meta-return: In a block of an item. |
| `edit-list-insert-quote-last` | M8-T09 | org-meta-return: In a block, after its last item. |
| `edit-list-insert-drawer` | M8-T09 | org-meta-return: In a drawer. |
| `edit-list-insert-source` | M8-T09 | org-meta-return: An item with a source block, whose contents move with it. |
| `edit-list-insert-link` | M8-T09 | org-meta-return: The caret is after a link. |
| `edit-list-insert-adapt` | M8-T09 | org-meta-return: adapt_indentation = true changes nothing in a list. |
| `edit-list-return-end` | M8-T09 | org-return: RET at the end of an item starts a line of its body, not an item. |
| `edit-list-return-middle` | M8-T09 | org-return: RET in the text of an item: the rest stays in the item. |
| `edit-list-return-empty` | M8-T09 | org-return: RET in an item without text does not end the list. |
| `edit-list-return-empty-box` | M8-T09 | org-return: The same with a box. |
| `edit-list-indent` | M8-T09 | org-indent-item: An item goes under the one before it. |
| `edit-list-indent-offset` | M8-T09 | org-indent-item: An item goes under the one before it, with list_indent_offset = 2. |
| `edit-list-indent-ordered` | M8-T09 | org-indent-item: The numbers of both lists are made again. |
| `edit-list-indent-ordered-offset` | M8-T09 | org-indent-item: The numbers of both lists are made again, with list_indent_offset = 2. |
| `edit-list-indent-children` | M8-T09 | org-indent-item: The children of the item stay where they are. |
| `edit-list-indent-children-offset` | M8-T09 | org-indent-item: The children of the item stay where they are, with list_indent_offset = 2. |
| `edit-list-indent-tree` | M8-T09 | org-indent-item-tree: The children move with the item. |
| `edit-list-indent-tree-offset` | M8-T09 | org-indent-item-tree: The children move with the item, with list_indent_offset = 2. |
| `edit-list-indent-joins` | M8-T09 | org-indent-item: The item before has children already: the bullet follows theirs. |
| `edit-list-indent-tree-joins` | M8-T09 | org-indent-item-tree: The same with its children. |
| `edit-list-indent-first` | M8-T09 | org-indent-item: The first item cannot be indented alone. |
| `edit-list-indent-first-child` | M8-T09 | org-indent-item: The first child cannot be indented. |
| `edit-list-indent-tree-first-child` | M8-T09 | org-indent-item-tree: The same with its children. |
| `edit-list-indent-tree-byte-order-mark` | M8-T09 | org-indent-item-tree: The first line, after a byte order mark. |
| `edit-list-indent-tree-top` | M8-T09 | org-indent-item-tree: On the first item the whole list moves, by one column. |
| `edit-list-indent-tree-top-odd` | M8-T09 | org-indent-item-tree: The same with #+STARTUP: odd: two columns. |
| `edit-list-indent-tree-top-tab` | M8-T09 | org-indent-item-tree: The whole list reaches the eighth column. |
| `edit-list-outdent-tree-top` | M8-T09 | org-outdent-item-tree: The whole list moves back by one column. |
| `edit-list-outdent-tree-top-star` | M8-T09 | org-outdent-item-tree: At the margin a star becomes a dash. |
| `edit-list-outdent-tree-top-margin` | M8-T09 | org-outdent-item-tree: The whole list is at the margin. |
| `edit-list-outdent-tree-top-margin-odd` | M8-T09 | org-outdent-item-tree: One column is not enough for a file with odd levels. |
| `edit-list-indent-body` | M8-T09 | org-indent-item: The lines of the item move with it, blank ones and blocks too. |
| `edit-list-indent-body-offset` | M8-T09 | org-indent-item: The lines of the item move with it, blank ones and blocks too, with list_indent_offset = 2. |
| `edit-list-indent-body-left` | M8-T09 | org-indent-item: A line that is not under the text of its item. |
| `edit-list-indent-boxes` | M8-T09 | org-indent-item: The boxes and the cookies follow. |
| `edit-list-indent-boxes-offset` | M8-T09 | org-indent-item: The boxes and the cookies follow, with list_indent_offset = 2. |
| `edit-list-indent-caret-start` | M8-T09 | org-indent-item: The caret at the start of the line. |
| `edit-list-indent-caret-bullet` | M8-T09 | org-indent-item: The caret after the bullet. |
| `edit-list-indent-caret-number` | M8-T09 | org-indent-item: The caret in a number that changes. |
| `edit-list-indent-tabs` | M8-T09 | org-indent-item: The item reaches the eighth column: a tab. |
| `edit-list-indent-adapt` | M8-T09 | org-indent-item: adapt_indentation = true changes nothing in a list. |
| `edit-list-indent-star` | M8-T09 | org-indent-item: Stars under stars. |
| `edit-list-indent-bullet-spaces` | M8-T09 | org-indent-item: Two spaces after the bullets. |
| `edit-list-indent-quote` | M8-T09 | org-indent-item: In a block. |
| `edit-list-indent-counter` | M8-T09 | org-indent-item: An item with a counter. |
| `edit-list-outdent` | M8-T09 | org-outdent-item: The last child goes after its parent. |
| `edit-list-outdent-offset` | M8-T09 | org-outdent-item: The last child goes after its parent, with list_indent_offset = 2. |
| `edit-list-outdent-middle` | M8-T09 | org-outdent-item: The children after it become its children. |
| `edit-list-outdent-middle-offset` | M8-T09 | org-outdent-item: The children after it become its children, with list_indent_offset = 2. |
| `edit-list-outdent-ordered` | M8-T09 | org-outdent-item: The numbers of both lists are made again. |
| `edit-list-outdent-ordered-offset` | M8-T09 | org-outdent-item: The numbers of both lists are made again, with list_indent_offset = 2. |
| `edit-list-outdent-top` | M8-T09 | org-outdent-item: An item of the first level. |
| `edit-list-outdent-tree-top-level` | M8-T09 | org-outdent-item-tree: The same with its children. |
| `edit-list-outdent-children` | M8-T09 | org-outdent-item: An item with children cannot go without them. |
| `edit-list-outdent-tree` | M8-T09 | org-outdent-item-tree: The children move with the item. |
| `edit-list-outdent-tree-offset` | M8-T09 | org-outdent-item-tree: The children move with the item, with list_indent_offset = 2. |
| `edit-list-outdent-boxes` | M8-T09 | org-outdent-item: The boxes and the cookies follow. |
| `edit-list-outdent-star` | M8-T09 | org-outdent-item: A star under a dash that goes to the margin. |
| `edit-list-outdent-text-after` | M8-T09 | org-outdent-item: Text after the children belongs to the parent. |
| `edit-list-outdent-text-after-child` | M8-T09 | org-outdent-item: Text after the last child, with a child that moves out. |
| `edit-list-indent-text-after` | M8-T09 | org-indent-item: Text of the item after its children. |
| `edit-list-move-down` | M8-T09 | org-move-item-down: An item and the next one change places. |
| `edit-list-move-up` | M8-T09 | org-move-item-up: An item and the one before change places. |
| `edit-list-move-down-children` | M8-T09 | org-move-item-down: Children and body move with the item. |
| `edit-list-move-up-children` | M8-T09 | org-move-item-up: The same upwards. |
| `edit-list-move-down-ordered` | M8-T09 | org-move-item-down: The numbers stay in order. |
| `edit-list-move-up-ordered-ten` | M8-T09 | org-move-item-up: The number gets shorter: the text moves and the caret keeps its column. |
| `edit-list-move-up-counter` | M8-T09 | org-move-item-up: The first item has a counter. |
| `edit-list-move-down-blank` | M8-T09 | org-move-item-down: The blank lines stay in their places. |
| `edit-list-move-down-blank-uneven` | M8-T09 | org-move-item-down: One blank line, then none. |
| `edit-list-move-down-last` | M8-T09 | org-move-item-down: The last item. |
| `edit-list-move-down-byte-order-mark` | M8-T09 | org-move-item-down: The first line, after a byte order mark. |
| `edit-list-move-up-first` | M8-T09 | org-move-item-up: The first item. |
| `edit-list-move-up-first-child` | M8-T09 | org-move-item-up: The first child. |
| `edit-list-move-up-child` | M8-T09 | org-move-item-up: A child among its siblings. |
| `edit-list-move-up-child-offset` | M8-T09 | org-move-item-up: A child among its siblings, with list_indent_offset = 2. |
| `edit-list-move-down-link` | M8-T09 | org-move-item-down: The caret after a link, whose hidden part has no column. |
| `edit-list-move-down-wide` | M8-T09 | org-move-item-down: The caret after wide characters. |
| `edit-list-move-down-caret-bullet` | M8-T09 | org-move-item-down: The caret at the start of the line. |
| `edit-list-move-down-fixes` | M8-T09 | org-move-item-down: The list is repaired at the same time. |
| `edit-list-move-down-cookies` | M8-T09 | org-move-item-down: The cookies are left as they are. |
| `edit-list-move-down-tabs` | M8-T09 | org-move-item-down: Items at the eighth column. |
| `edit-list-move-down-quote` | M8-T09 | org-move-item-down: In a block. |
| `edit-list-repair-numbers` | M8-T09 | org-list-repair: Numbers, bullets and indentation are made right. |
| `edit-list-repair-numbers-offset` | M8-T09 | org-list-repair: Numbers, bullets and indentation are made right, with list_indent_offset = 2. |
| `edit-list-repair-counter` | M8-T09 | org-list-repair: Counters give the numbers. |
| `edit-list-repair-counter-first` | M8-T09 | org-list-repair: A counter on the first item. |
| `edit-list-repair-counter-letter` | M8-T09 | org-list-repair: A counter that is a letter. |
| `edit-list-repair-body` | M8-T09 | org-list-repair: The body of an item keeps its shape. |
| `edit-list-repair-body-offset` | M8-T09 | org-list-repair: The body of an item keeps its shape, with list_indent_offset = 2. |
| `edit-list-repair-boxes` | M8-T09 | org-list-repair: A box above others follows them; the cookies are left. |
| `edit-list-repair-right` | M8-T09 | org-list-repair: A list that is right. |
| `edit-list-repair-caret-spaces` | M8-T09 | org-list-repair: The caret in the spaces after a bullet keeps those that follow it. |
| `edit-list-repair-caret-start` | M8-T09 | org-list-repair: The caret before a bullet that changes. |
| `edit-list-repair-caret-child` | M8-T09 | org-list-repair: The caret in the indentation of a child that moves. |
| `edit-list-repair-caret-text` | M8-T09 | org-list-repair: The caret in the text of a child that moves. |
| `edit-list-repair-drawer` | M8-T09 | org-list-repair: In a drawer. |
| `edit-list-repair-example` | M8-T09 | org-list-repair: An example in an item that moves. |
| `edit-list-repair-description` | M8-T09 | org-list-repair: A list of terms. |
| `edit-list-repair-empty` | M8-T09 | org-list-repair: Items without text. |
| `edit-list-repair-two-spaces-after` | M8-T09 | org-list-repair: Text after the children, deeper than they are. |
| `edit-list-cycle-dash` | M8-T09 | org-cycle-list-bullet: From dash to plus. |
| `edit-list-cycle-dash-offset` | M8-T09 | org-cycle-list-bullet: From dash to plus, with list_indent_offset = 2. |
| `edit-list-cycle-plus-margin` | M8-T09 | org-cycle-list-bullet: At the margin there is no star: plus gives numbers. |
| `edit-list-cycle-plus-margin-offset` | M8-T09 | org-cycle-list-bullet: At the margin there is no star: plus gives numbers, with list_indent_offset = 2. |
| `edit-list-cycle-plus` | M8-T09 | org-cycle-list-bullet: Away from the margin: plus gives stars. |
| `edit-list-cycle-star` | M8-T09 | org-cycle-list-bullet: Stars give numbers. |
| `edit-list-cycle-number` | M8-T09 | org-cycle-list-bullet: From 1. to 1). |
| `edit-list-cycle-parenthesis` | M8-T09 | org-cycle-list-bullet: From 1) to a dash. |
| `edit-list-cycle-counter` | M8-T09 | org-cycle-list-bullet: Counters give the numbers. |
| `edit-list-cycle-description` | M8-T09 | org-cycle-list-bullet: Terms have no numbers. |
| `edit-list-cycle-previous` | M8-T09 | org-cycle-list-bullet: Backwards. |
| `edit-list-cycle-previous-number` | M8-T09 | org-cycle-list-bullet: Backwards from numbers, at the margin. |
| `edit-list-cycle-caret-start` | M8-T09 | org-cycle-list-bullet: The caret at the start of the line. |
| `edit-list-cycle-caret-bullet` | M8-T09 | org-cycle-list-bullet: The caret between the bullet and the text. |
| `edit-list-cycle-caret-indentation` | M8-T09 | org-cycle-list-bullet: The caret in the indentation. |
| `edit-list-cycle-caret-text` | M8-T09 | org-cycle-list-bullet: The caret directly before the text. |
| `edit-list-cycle-bullet-spaces` | M8-T09 | org-cycle-list-bullet: Several spaces after the bullets. |
| `edit-list-cycle-child-first` | M8-T09 | org-cycle-list-bullet: The bullets of the children stay. |
| `edit-list-toggle` | M8-T09 | org-toggle-checkbox: The caret stays in the text. |
| `edit-list-toggle-caret-box` | M8-T09 | org-toggle-checkbox: The caret in the box goes before it. |
| `edit-list-toggle-caret-box-end` | M8-T09 | org-toggle-checkbox: The caret before the closing bracket. |
| `edit-list-toggle-caret-start` | M8-T09 | org-toggle-checkbox: The caret at the start of the line. |
| `edit-list-toggle-caret-bullet` | M8-T09 | org-toggle-checkbox: The caret after the bullet. |
| `edit-list-toggle-caret-spaces` | M8-T09 | org-toggle-checkbox: Spaces after the bullet go away around the caret. |
| `edit-list-toggle-caret-after-spaces` | M8-T09 | org-toggle-checkbox: The same with the caret in the text. |
| `edit-list-toggle-parents` | M8-T09 | org-toggle-checkbox: Boxes above and cookies follow. |
| `edit-list-toggle-caret-cookie` | M8-T09 | org-toggle-checkbox: The caret after a cookie that gets longer. |
| `edit-list-toggle-headline` | M8-T09 | org-toggle-checkbox: On the headline: every box, and the tags are aligned. |
| `edit-list-toggle-add` | M8-T09 | org-toggle-checkbox: C-u: a box comes before the text. |
| `edit-list-toggle-add-caret-text` | M8-T09 | org-toggle-checkbox: C-u with the caret directly before the text. |
| `edit-list-toggle-add-counter` | M8-T09 | org-toggle-checkbox: C-u on an item with a counter. |
| `edit-list-toggle-remove` | M8-T09 | org-toggle-checkbox: C-u: the box goes away. |
| `edit-list-toggle-remove-caret-box` | M8-T09 | org-toggle-checkbox: C-u with the caret in the box. |
| `edit-list-toggle-partial` | M8-T09 | org-toggle-checkbox: C-u C-u: the box becomes partial. |
| `edit-list-toggle-ordered` | M8-T09 | org-toggle-checkbox: In an ordered entry a box waits for those before it. |
| `edit-list-insert-box-children-shift` | M8-T09 | org-insert-todo-heading: M-S-RET: the number gets longer and a child has to move, whose place Emacs has lost. |
| `edit-list-outdent-tree-stars` | M8-T09 | org-outdent-item-tree: Stars in the body reach the margin: Emacs makes a headline of them. |
| `edit-list-insert-box-cookies-longer` | M8-T09 | org-insert-todo-heading: M-S-RET: a cookie above gets longer, and the caret is still in the new item. |
| `edit-list-insert-bare-bullet-body` | M8-T09 | org-meta-return: The space after a bare bullet moves the body. |
| `edit-list-insert-term-end` | M8-T09 | org-meta-return: After the two colons of a term. |
| `edit-list-insert-description-child` | M8-T09 | org-meta-return: In a list of terms inside an item: both spaces before the two colons stay. |
| `edit-list-insert-description-repaired` | M8-T09 | org-meta-return: The same where the bullet of the new item is not that of the list. |
| `edit-list-toggle-caret-after-box` | M8-T09 | org-toggle-checkbox: The caret directly after the box stays there. |
| `edit-list-toggle-text-after` | M8-T09 | org-toggle-checkbox: Emacs also moves the text after the children to their column; the operation F18 does not. |
| `edit-list-cycle-tab` | M8-T09 | org-cycle-list-bullet: The caret in an item that is indented by a tab. |
| `edit-list-cycle-tab-moved` | M8-T09 | org-cycle-list-bullet: The same where the item moves. |
| `edit-list-repair-body-margin` | M8-T09 | org-list-repair: A line of the body does not go as far left as the bullet. |
| `edit-list-move-down-link-hidden` | M8-T09 | org-move-item-down: The caret in the hidden part of a link. |
| `edit-list-move-up-link-ten` | M8-T09 | org-move-item-up: The number gets shorter, and the caret after a link keeps its column. |
| `edit-list-move-up-link-end` | M8-T09 | org-move-item-up: The same directly after the link. |
| `edit-list-move-down-tab-lost` | M8-T09 | org-move-item-down: The item loses its tab, and the caret keeps its column as far as the line goes. |
| `edit-list-toggle-headline-tags` | M8-T09 | org-toggle-checkbox: The caret in the tags moves with them. |
| `edit-list-toggle-headline-blanks` | M8-T09 | org-toggle-checkbox: The caret in the blanks before the tags keeps its column. |
| `edit-list-toggle-headline-cookie` | M8-T09 | org-toggle-checkbox: The caret in a cookie of the headline goes after it. |
| `edit-list-toggle-radio` | M8-T09 | org-toggle-checkbox: In a radio list the other items lose their check. |
| `edit-list-toggle-tab` | M8-T09 | org-toggle-checkbox: The box of an item that is indented by a tab. |
| `edit-list-toggle-byte-order-mark` | M8-T09 | org-toggle-checkbox: The box of an item, and a cookie on the first line after a byte order mark. |
| `edit-list-toggle-byte-order-mark-first` | M8-T09 | org-toggle-checkbox: The box on the first line, after a byte order mark. |
| `edit-list-toggle-byte-order-mark-start` | M8-T09 | org-toggle-checkbox: The same, the caret at the start of the line. |
| `edit-list-toggle-byte-order-mark-cookie` | M8-T09 | org-toggle-checkbox: A cookie, and a box that is rewritten, on the first line after a byte order mark, the caret in the cookie. |
| `edit-list-toggle-byte-order-mark-headline` | M8-T09 | org-toggle-checkbox: On a headline with a cookie, after a byte order mark. |
| `edit-list-insert-box-parent-split` | M8-T09 | org-insert-todo-heading: M-S-RET in an item with children: the text after the caret takes them along. |
| `edit-list-insert-box-parent-end` | M8-T09 | org-insert-todo-heading: M-S-RET at the end of the line of an item with children. |
| `edit-list-insert-tab-parent-split` | M8-T09 | org-meta-return: M-RET in an item with a child, both indented by tabs. |
| `edit-list-insert-description-parent-split` | M8-T09 | org-meta-return: M-RET in a term's text, with a child. |
| `state-with-properties-new-drawer` | F01 | Two properties, then a done state: the drawer goes under the planning line that CLOSED makes. |
| `state-with-properties-existing-drawer` | F01 | The properties go to the end of the drawer that is there, and the record of the state under it. |
| `state-with-properties-empty-value` | F01 | A property without a value gets one at its place, then the state changes. |
| `state-with-properties-note` | F01 | The change of state asks for a note. |
| `state-with-properties-closing-note` | F01 | The completion asks for a note. |
| `state-with-properties-logbook` | F01 | The properties go between the planning line and a logbook that is there. |
| `state-with-properties-repeat` | F01 | The entry repeats: LAST_REPEAT goes after the properties that were set before. |
| `state-with-properties-repeat-state-first` | F01 | The other order leaves other bytes: the property goes after LAST_REPEAT. |
| `state-with-properties-repeat-to-state` | F01 | A property set before says which state follows the completion. |
| `state-with-properties-logging` | F01 | LOGGING set before is heeded by the change of state. |
| `state-with-properties-logging-state-first` | F01 | LOGGING set after comes too late: the record is there. |
| `state-with-properties-adapt-indentation` | F01 | Everything that is new is indented under the title. |
| `state-with-properties-parent-cookie` | F01 | The cookie of the entry above counts the new state. |
| `state-with-properties-from-none` | F01 | An entry without a state gets a property and its first one. |
| `sum-durations` | M13-T12 | How long the units of a duration are, and a total in hours. |
| `sum-durations-days` | M13-T12 | A total with days of 24 hours. |
| `sum-durations-decimal` | M13-T12 | A total in hours with two decimals. |
| `sum-durations-working-days` | M13-T12 | Days of 8 hours and weeks of 5 days change the units d and w, and the days of a total; a month and a year stay. |
| `todo-done-without-time` | F01 | log.done_with_time = false: CLOSED has the date only. |
| `todo-done-without-time-note` | F01 | log.done_with_time = false: the record of a note keeps its time. |
| `todo-remove-keeps-closed` | F01 | log.keep_closed = true: CLOSED stays when the keyword is removed. |
| `todo-reopen-not-kept-closed` | F01 | log.keep_closed = true: CLOSED goes away when the entry is opened again. |
