package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.preferences.PreferenceProblem.Severity;

/** One row per validation rule: the text, with {@code /} for a line end, and what is reported. */
class PreferencesValidationTest {
  private final PreferencesReader reader = new PreferencesReader();

  // Types.

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
"""
log = 1                             | 1:7: log: expected a table, found 1
[[log]]                             | 1:1: log: expected a table, found an array
[view]                              | 1:1: view: expected an array, found a table
view = [1]                          | 1:9: view[0]: expected a table, found 1
[tags]/inherit = "yes"              | 2:11: tags.inherit: expected true or false, found the text "yes"
agenda.skip_timestamp_if_done = "x" | 1:33: agenda.skip_timestamp_if_done: expected true or false, found the text "x"
[tags]/column = "x"                 | 2:10: tags.column: expected a whole number, found the text "x"
[tags]/column = 1.5                 | 2:10: tags.column: expected a whole number, found 1.5
[tags]/persistent = "a"             | 2:14: tags.persistent: expected an array, found the text "a"
[tags]/persistent = ["a", 2]        | 2:20: tags.persistent[1]: expected a tag: letters, digits, _, @, # or %, found 2
[git]/repository = 1                | 2:14: git.repository: expected a text that is not empty, found 1
ui.palette = 1                      | 1:14: ui.palette: expected a text, found 1
shortcuts.a = 1                     | 1:15: shortcuts.a: expected a text, found 1
[ui]/theme = {}                     | 2:9: ui.theme: expected "system", "light" or "dark", found a table
""")
  void wrongType(String text, String expected) {
    assertErrors(text, expected);
  }

  // Words.

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
"""
todo.sequence = [{ type = "x", done = ["D"] }] | 1:27: todo.sequence[0].type: expected "sequence" or "type", found the text "x"
todo.keyword.DONE.log_enter = "x"   | 1:31: todo.keyword.DONE.log_enter: expected "none", "time" or "note", found the text "x"
todo.keyword.DONE.log_leave = "x"   | 1:31: todo.keyword.DONE.log_leave: expected "none", "time" or "note", found the text "x"
log.done = "Time"                   | 1:12: log.done: expected "none", "time" or "note", found the text "Time"
log.reschedule = "x"                | 1:18: log.reschedule: expected "none", "time" or "note", found the text "x"
log.redeadline = "x"                | 1:18: log.redeadline: expected "none", "time" or "note", found the text "x"
log.repeat = "x"                    | 1:14: log.repeat: expected "none", "time" or "note", found the text "x"
format.blank_before_new_entry = "x" | 1:33: format.blank_before_new_entry: expected "auto", "always" or "never", found the text "x"
ids.ensure = "x"                    | 1:14: ids.ensure: expected "never", "created", "touched" or "file", found the text "x"
ids.case = "x"                      | 1:12: ids.case: expected "lower" or "upper", found the text "x"
startup.folded = "x"                | 1:18: startup.folded: expected "overview", "content", "show2levels", "show3levels", "show4levels", "show5levels", "showall" or "showeverything", found the text "x"
property = [{ key = "K", type = "x" }] | 1:33: property[0].type: expected "text", "integer", "decimal", "duration", "enum", "date", "url" or "uuid", found the text "x"
agenda.week_start = "Monday"        | 1:21: agenda.week_start: expected "monday", "tuesday", "wednesday", "thursday", "friday", "saturday" or "sunday", found the text "Monday"
agenda.default_span = "x"           | 1:23: agenda.default_span: expected "day", "week", "fortnight", "month" or "year", found the text "x"
view = [{ name = "V", block = [{ query = "q", group_by = "x" }] }] | 1:58: view[0].block[0].group_by: expected "day", "month", "category", "keyword", "tag", "parent", "file", "none" or "property:KEY", found the text "x"
view = [{ name = "V", block = [{ query = "q", group_by = "property:" }] }] | 1:58: view[0].block[0].group_by: expected "day", "month", "category", "keyword", "tag", "parent", "file", "none" or "property:KEY", found the text "property:"
view = [{ name = "V", block = [{ agenda = "x" }] }] | 1:43: view[0].block[0].agenda: expected "day", "week", "fortnight", "month" or "year", found the text "x"
agenda.color_by = "x"               | 1:19: agenda.color_by: expected "category", "keyword", "tag", "priority", "file" or "none", found the text "x"
agenda.log_mode = ["clock", "x"]    | 1:29: agenda.log_mode[1]: expected "closed", "clock" or "state", found the text "x"
capture.position = "x"              | 1:20: capture.position: expected "first-child", "last-child", "by-date-desc" or "ask", found the text "x"
notes.daily.mode = "x"              | 1:20: notes.daily.mode: expected "file-per-day", "datetree" or "off", found the text "x"
notes.new_note_template = ["{title}", "{Title}"] | 1:39: notes.new_note_template[1]: expected a text whose only words in braces are {title}, {yyyy}, {MM}, {dd}, {HH}, {mm}, {now}, {id} ({{ and }} are braces), found the text "{Title}"
notes.daily.file_name = "{title}.org" | 1:25: notes.daily.file_name: expected a text whose only words in braces are {yyyy}, {MM}, {dd} ({{ and }} are braces), found the text "{title}.org"
notes.daily.file_name = " "         | 1:25: notes.daily.file_name: expected a text whose only words in braces are {yyyy}, {MM}, {dd} ({{ and }} are braces), found the text " "
notes.daily.template = ["{EEE}"]    | 1:25: notes.daily.template[0]: expected a text whose only words in braces are {yyyy}, {MM}, {dd}, {xxxx}, {ww}, {d}, {EEEE}, {MMMM}, {HH}, {mm}, {now}, {id} ({{ and }} are braces), found the text "{EEE}"
notes.daily.file_name = "{EEEE}.org" | 1:25: notes.daily.file_name: expected a text whose only words in braces are {yyyy}, {MM}, {dd} ({{ and }} are braces), found the text "{EEEE}.org"
notes.daily.file_name = "{d}.org"   | 1:25: notes.daily.file_name: expected a text whose only words in braces are {yyyy}, {MM}, {dd} ({{ and }} are braces), found the text "{d}.org"
notes.weekly.file_name = "{MMMM}.org" | 1:26: notes.weekly.file_name: expected a text whose only words in braces are {yyyy}, {MM}, {dd}, {xxxx}, {ww} ({{ and }} are braces), with {xxxx} wherever {ww} is, found the text "{MMMM}.org"
notes.daily.carry_over = true       | 1:26: notes.daily.carry_over: expected "offer" or "off", found true
notes.daily.properties = ["Mood"]   | 1:27: notes.daily.properties[0]: no such property is declared
notes.weekly.file_name = "{ww}.org" | 1:26: notes.weekly.file_name: expected a text whose only words in braces are {yyyy}, {MM}, {dd}, {xxxx}, {ww} ({{ and }} are braces), with {xxxx} wherever {ww} is, found the text "{ww}.org"
notes.daily.entry = "{text}"        | 1:21: notes.daily.entry: expected a text whose only words in braces are {text}, {yyyy}, {MM}, {dd}, {xxxx}, {ww}, {d}, {EEEE}, {MMMM}, {HH}, {mm}, {now} ({{ and }} are braces), with a star at its start and {text} in it, found the text "{text}"
refile.targets = [{ scope = "x", max_level = 1 }] | 1:29: refile.targets[0].scope: expected "workspace", found the text "x"
emacs.lock_files = "x"              | 1:20: emacs.lock_files: expected "warn", "refuse" or "ignore", found the text "x"
ui.sidebar.notes = "x"              | 1:20: ui.sidebar.notes: expected "tree" or "flat", found the text "x"
ui.sidebar.groups = ["tags", "Tags"] | 1:30: ui.sidebar.groups[1]: expected "views", "pinned", "recent", "files", "notes", "categories", "tags" or "calendars", found the text "Tags"
ui.sidebar.groups = ["tags", "views", "tags"] | 1:39: ui.sidebar.groups[2]: the group "tags" is named twice
ui.sidebar.categories_order = "x"   | 1:31: ui.sidebar.categories_order: expected "name" or "count", found the text "x"
ui.sidebar.side = "x"               | 1:19: ui.sidebar.side: expected "layout", "left" or "right", found the text "x"
ui.sidebar.recent_count = 51        | 1:27: ui.sidebar.recent_count: expected a whole number from 0 to 50, found 51
ui.sidebar.show_counts = 1          | 1:26: ui.sidebar.show_counts: expected true or false, found 1
ui.start_page = "x"                 | 1:17: ui.start_page: expected "layout", "last", "journal", "calendar" or "first-view", found the text "x"
ui.tabs = []                        | 1:11: ui.tabs: expected at least one item
ui.header_views = "day"             | 1:19: ui.header_views: expected an array, found the text "day"
ui.focus_width = 399                | 1:18: ui.focus_width: expected a whole number from 400 to 2000, found 399
ui.notices_seconds = 121            | 1:22: ui.notices_seconds: expected a whole number from 0 to 120, found 121
ui.inspector.show_source = "x"      | 1:28: ui.inspector.show_source: expected true or false, found the text "x"
ui.outline.show_text = "x"          | 1:24: ui.outline.show_text: expected true or false, found the text "x"
ui.outline.body_lines = 0           | 1:25: ui.outline.body_lines: expected a whole number from 1 to 20, found 0
ui.language = "x"                   | 1:15: ui.language: expected "system", "fr" or "en", found the text "x"
ui.layout = "x"                     | 1:13: ui.layout: expected "journal", "panes", "focus", "planner" or "strip", found the text "x"
ui.strip.side = "x"                 | 1:17: ui.strip.side: expected "right" or "left", found the text "x"
ui.strip.on_top = "x"               | 1:19: ui.strip.on_top: expected true or false, found the text "x"
ui.page.sections = "x" | 1:20: ui.page.sections: expected "open" or "startup", found the text "x"
ui.page.facts = ["tag"] | 1:18: ui.page.facts[0]: expected "state", "priority", "tags" or "dates", found the text "tag"
ui.journal.parts = ["x"] | 1:21: ui.journal.parts[0]: expected "schedule", "to-do", "late", "deadlines", "under-way", "earlier-notes", "habits", "done" or "system_reminders", found the text "x"
ui.journal.parts = ["late", "phone"]/[[ui.journal.section]]/name = "Phone"/query = "tag:a" | 1:29: ui.journal.parts[1]: expected "schedule", "to-do", "late", "deadlines", "under-way", "earlier-notes", "habits", "done", "system_reminders" or "Phone", found the text "phone"
ui.journal.under_way = "sched:never" | 1:24: ui.journal.under_way: expected a query as in the search field, such as todo:active, found the text "sched:never"
ui.journal.scheduled_before_deadline = "x" | 1:40: ui.journal.scheduled_before_deadline: expected "under-way" or "late", found the text "x"
ui.journal.done = "clock" | 1:19: ui.journal.done: expected an array, found the text "clock"
ui.journal.on_this_day = "x" | 1:26: ui.journal.on_this_day: expected true or false, found the text "x"
ui.journal.stream_order = "x" | 1:27: ui.journal.stream_order: expected "newest-first" or "oldest-first", found the text "x"
[[ui.journal.section]]/name = "A"/query = "(" | 3:9: ui.journal.section[0].query: expected a query as in the search field, such as todo:active, found the text "("
[[ui.journal.section]]/name = "A"/query = "tag:a"/on = "x" | 4:6: ui.journal.section[0].on: expected "today" or "every-day", found the text "x"
agenda.inactive_timestamps = 1      | 1:30: agenda.inactive_timestamps: expected true or false, found 1
ui.journal.parts = ["to-do", "to-do"] | 1:30: ui.journal.parts[1]: the part "to-do" is named twice
ui.journal.parts = [] | 1:20: ui.journal.parts: expected at least one item
ui.menu.in_window = "x" | 1:21: ui.menu.in_window: expected true or false, found the text "x"
ui.menu.form = "x" | 1:16: ui.menu.form: expected "bar" or "button", found the text "x"
ui.journal.line_detail = "x" | 1:26: ui.journal.line_detail: expected "place", "category" or "none", found the text "x"
links.file_paths = "x" | 1:20: links.file_paths: expected "relative" or "absolute", found the text "x"
links.mentions_shown = 0 | 1:24: links.mentions_shown: expected a whole number from 1 to 200, found 0
links.shown = 501 | 1:15: links.shown: expected a whole number from 1 to 500, found 501
editor.image_width = 4001 | 1:22: editor.image_width: expected a whole number from 0 to 4000, found 4001
editor.tab_writes = "x" | 1:21: editor.tab_writes: expected "tab" or "spaces", found the text "x"
editor.caret = "x" | 1:16: editor.caret: expected "bar" or "block", found the text "x"
editor.search_case = "x" | 1:22: editor.search_case: expected "smart", "ignore" or "exact", found the text "x"
editor.wrap = "x" | 1:15: editor.wrap: expected true or false, found the text "x"
editor.text_width = 401 | 1:21: editor.text_width: expected a whole number from 0 to 400, found 401
editor.highlight_current_line = "x" | 1:33: editor.highlight_current_line: expected true or false, found the text "x"
editor.line_numbers = "x" | 1:23: editor.line_numbers: expected "off", "absolute" or "relative", found the text "x"
editor.auto_pair = 1 | 1:20: editor.auto_pair: expected true or false, found 1
editor.hide_leading_stars = "x" | 1:29: editor.hide_leading_stars: expected true or false, found the text "x"
editor.enter_on_empty_item = "x" | 1:30: editor.enter_on_empty_item: expected "newline" or "end-list", found the text "x"
editor.autosave_seconds = 601 | 1:27: editor.autosave_seconds: expected a whole number from 0 to 600, found 601
ui.page.text_width = 201 | 1:22: ui.page.text_width: expected a whole number from 0 to 200, found 201
ui.density = "x"                    | 1:14: ui.density: expected "comfortable" or "compact", found the text "x"
editor.keymap = "x"                 | 1:17: editor.keymap: expected "macos", "emacs" or "vim", found the text "x"
attach.open_extensions = [".html"] | 1:27: attach.open_extensions[0]: expected a file extension without its dot: 1 to 16 of a-z, 0-9, _, + and -, found the text ".html"
attach.open_extensions = ["HTML"] | 1:27: attach.open_extensions[0]: expected a file extension without its dot: 1 to 16 of a-z, 0-9, _, + and -, found the text "HTML"
attach.open_extensions = ["a b"] | 1:27: attach.open_extensions[0]: expected a file extension without its dot: 1 to 16 of a-z, 0-9, _, + and -, found the text "a b"
attach.open_extensions = [""] | 1:27: attach.open_extensions[0]: expected a file extension without its dot: 1 to 16 of a-z, 0-9, _, + and -, found the text ""
attach.open_extensions = ["aaaaaaaaaaaaaaaaa"] | 1:27: attach.open_extensions[0]: expected a file extension without its dot: 1 to 16 of a-z, 0-9, _, + and -, found the text "aaaaaaaaaaaaaaaaa"
attach.open_extensions = ["html", "exe"] | 1:35: attach.open_extensions[1]: "exe" is the extension of programs or scripts, which orgami never opens
editor.inline_images = "x"          | 1:24: editor.inline_images: expected "file", "always" or "never", found the text "x"
format.duration_display = "x"       | 1:27: format.duration_display: expected "h:mm", "d h:mm" or "decimal", found the text "x"
report.csv_separator = ","          | 1:24: report.csv_separator: expected "comma", "semicolon" or "tab", found the text ","
menu_bar.show = ["late", "x"]       | 1:26: menu_bar.show[1]: expected "scheduled", "late", "deadline", "warning", "timestamp" or "diary", found the text "x"
ical.dates = ["x"]                  | 1:15: ical.dates[0]: expected "scheduled", "deadline", "timestamp" or "diary", found the text "x"
ical.categories = ["x"]             | 1:20: ical.categories[0]: expected "tags", "own-tags", "category" or "keyword", found the text "x"
reminder = [{ query = "q", dates = ["x"] }] | 1:37: reminder[0].dates[0]: expected "scheduled", "deadline" or "timestamp", found the text "x"
git.environment = "x"               | 1:19: git.environment: expected "shell" or "inherit", found the text "x"
git.commit = "x"                    | 1:14: git.commit: expected "auto" or "manual", found the text "x"
[git]/sync = true                   | 2:8: git.sync: expected "auto" or "manual", found true
history.compare = "x"               | 1:19: history.compare: expected "previous" or "now", found the text "x"
git.commit_message = "at {now}"     | 1:22: git.commit_message: expected a text whose only words in braces are {yyyy}, {MM}, {dd}, {HH}, {mm}, {count}, {host}, {summary} ({{ and }} are braces), found the text "at {now}"
git.commit_message = " "            | 1:22: git.commit_message: expected a text whose only words in braces are {yyyy}, {MM}, {dd}, {HH}, {mm}, {count}, {host}, {summary} ({{ and }} are braces), found the text " "
""")
  void unknownWord(String text, String expected) {
    assertErrors(text, expected);
  }

  // Texts and numbers.

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
"""
todo.sequence = [{ done = ["A B"] }] | 1:28: todo.sequence[0].done[0]: expected a word without space, parenthesis or bar, found the text "A B"
todo.sequence = [{ done = ["A(a)"] }] | 1:28: todo.sequence[0].done[0]: expected a word without space, parenthesis or bar, found the text "A(a)"
todo.keyword."A B".key = "a"        | 1:1: todo.keyword."A B": expected as key a word without space, parenthesis or bar
todo.keyword.DONE.key = "dd"        | 1:25: todo.keyword.DONE.key: expected one character, found the text "dd"
todo.keyword.DONE.key = ""          | 1:25: todo.keyword.DONE.key: expected one character, found the text ""
todo.keyword.DONE.color = ""        | 1:27: todo.keyword.DONE.color: expected a text that is not empty, found the text ""
todo.keyword.DONE.requires = ["a b"] | 1:31: todo.keyword.DONE.requires[0]: expected a property name without space, found the text "a b"
tags.exclude_from_inheritance = ["a-b"] | 1:34: tags.exclude_from_inheritance[0]: expected a tag: letters, digits, _, @, # or %, found the text "a-b"
tags.key.a = "xy"                   | 1:14: tags.key.a: expected one character, found the text "xy"
tags.color."a b" = "x"              | 1:1: tags.color."a b": expected as key a tag: letters, digits, _, @, # or %
priorities.highest = "a"            | 1:22: priorities.highest: expected a capital letter, or a number from 0 to 64, found the text "a"
priorities.lowest = "65"            | 1:21: priorities.lowest: expected a capital letter, or a number from 0 to 64, found the text "65"
log.into_drawer = "A:B"             | 1:19: log.into_drawer: expected a drawer name: letters, digits, _ or -, found the text "A:B"
log.clock_into_drawer = "A B"       | 1:25: log.clock_into_drawer: expected true, false, a whole number or a drawer name: letters, digits, _ or -, found the text "A B"
log.clock_into_drawer = 0           | 1:25: log.clock_into_drawer: expected a whole number, at least 1, found 0
log.refile = "always"               | 1:14: log.refile: expected "none", "time" or "note", found the text "always"
todo.repeat_to_state = "A B"        | 1:24: todo.repeat_to_state: expected a word without space, parenthesis or bar, found the text "A B"
clock.when_another_runs = "kill"    | 1:27: clock.when_another_runs: expected "ask", "stop" or "discard", found the text "kill"
clock.rounding_minutes = 61         | 1:26: clock.rounding_minutes: expected a whole number from 0 to 60, found 61
checkboxes.hierarchical = 1         | 1:27: checkboxes.hierarchical: expected true or false, found 1
refile.position = "first"           | 1:19: refile.position: expected "last-child" or "first-child", found the text "first"
refile.show_path = "file"           | 1:20: refile.show_path: expected "file-and-path", "path" or "title", found the text "file"
refile.recent_count = 21            | 1:23: refile.recent_count: expected a whole number from 0 to 20, found 21
archive.context = ["time", "place"] | 1:28: archive.context[1]: expected "time", "file", "olpath", "olid", "category", "todo", "itags" or "ltags", found the text "place"
archive.inherited_tags = true       | 1:26: archive.inherited_tags: expected "never", "same-file" or "always", found true
format.day_names = "not a language" | 1:20: format.day_names: expected a language such as en or fr, found the text "not a language"
format.property_format = "%s"       | 1:26: format.property_format: expected a format with %s for the key and %s for the value, found the text "%s"
format.property_format = "%d %s"    | 1:26: format.property_format: expected a format with %s for the key and %s for the value, found the text "%d %s"
format.list_indent_offset = -1      | 1:29: format.list_indent_offset: expected a whole number, at least 0, found -1
workspace.max_file_size_kb = 0      | 1:30: workspace.max_file_size_kb: expected a whole number, at least 1, found 0
workspace.poll_seconds = 0          | 1:26: workspace.poll_seconds: expected a whole number from 1 to 60, found 0
workspace.poll_seconds = 61         | 1:26: workspace.poll_seconds: expected a whole number from 1 to 60, found 61
workspace.verify_minutes = 0        | 1:28: workspace.verify_minutes: expected a whole number from 1 to 60, found 0
workspace.verify_minutes = 61       | 1:28: workspace.verify_minutes: expected a whole number from 1 to 60, found 61
durations.hours_per_day = 0         | 1:27: durations.hours_per_day: expected a whole number from 1 to 24, found 0
durations.hours_per_day = 25        | 1:27: durations.hours_per_day: expected a whole number from 1 to 24, found 25
durations.days_per_week = 0         | 1:27: durations.days_per_week: expected a whole number from 1 to 7, found 0
durations.days_per_week = 8         | 1:27: durations.days_per_week: expected a whole number from 1 to 7, found 8
notifications.missed_days = -1      | 1:29: notifications.missed_days: expected a whole number from 0 to 30, found -1
notifications.missed_days = 31      | 1:29: notifications.missed_days: expected a whole number from 0 to 30, found 31
notifications.most_at_once = 0      | 1:30: notifications.most_at_once: expected a whole number from 1 to 10, found 0
notifications.most_at_once = 11     | 1:30: notifications.most_at_once: expected a whole number from 1 to 10, found 11
menu_bar.items = 0                  | 1:18: menu_bar.items: expected a whole number from 1 to 40, found 0
menu_bar.items = 41                 | 1:18: menu_bar.items: expected a whole number from 1 to 40, found 41
menu_bar.title_length = 19          | 1:25: menu_bar.title_length: expected a whole number from 20 to 200, found 19
menu_bar.title_length = 201         | 1:25: menu_bar.title_length: expected a whole number from 20 to 200, found 201
git.commit_idle_minutes = 0         | 1:27: git.commit_idle_minutes: expected a whole number from 1 to 120, found 0
git.commit_idle_minutes = 121       | 1:27: git.commit_idle_minutes: expected a whole number from 1 to 120, found 121
git.fetch_minutes = -1              | 1:21: git.fetch_minutes: expected 0 or a whole number from 5 to 1440, found -1
git.fetch_minutes = 1               | 1:21: git.fetch_minutes: expected 0 or a whole number from 5 to 1440, found 1
git.fetch_minutes = 4               | 1:21: git.fetch_minutes: expected 0 or a whole number from 5 to 1440, found 4
git.fetch_minutes = 1441            | 1:21: git.fetch_minutes: expected 0 or a whole number from 5 to 1440, found 1441
git.quit_seconds = -1               | 1:20: git.quit_seconds: expected a whole number from 0 to 60, found -1
git.quit_seconds = 61               | 1:20: git.quit_seconds: expected a whole number from 0 to 60, found 61
history.entry_versions = 49         | 1:26: history.entry_versions: expected a whole number from 50 to 5000, found 49
history.entry_versions = 5001       | 1:26: history.entry_versions: expected a whole number from 50 to 5000, found 5001
history.search_results = 19         | 1:26: history.search_results: expected a whole number from 20 to 2000, found 19
history.search_results = 2001       | 1:26: history.search_results: expected a whole number from 20 to 2000, found 2001
git.executable = "git"              | 1:18: git.executable: expected an absolute path, or one that starts with ~/, found the text "git"
git.executable = "C:git"            | 1:18: git.executable: expected an absolute path, or one that starts with ~/, found the text "C:git"
git.executable = "~git"             | 1:18: git.executable: expected an absolute path, or one that starts with ~/, found the text "~git"
git.executable = "~/"               | 1:18: git.executable: expected an absolute path, or one that starts with ~/, found the text "~/"
git.executable = "~/tools~/"       | 1:18: git.executable: expected an absolute path, or one that starts with ~/, found the text "~/tools~/"
git.executable = " "                | 1:18: git.executable: expected an absolute path, or one that starts with ~/, found the text " "
[history]/backups = 1 | 2:11: history.backups: expected true or false, found 1
ical.alarm_minutes = -1             | 1:22: ical.alarm_minutes: expected a whole number from 0 to 10080, found -1
ical.alarm_minutes = 10081          | 1:22: ical.alarm_minutes: expected a whole number from 0 to 10080, found 10081
ical.description = "yes"            | 1:20: ical.description: expected true or false, found the text "yes"
notifications.quiet_hours = 22      | 1:29: notifications.quiet_hours: expected a text, found 22
notifications.snooze = ["10m"]      | 1:25: notifications.snooze[0]: expected a duration such as 30min, 2h, 1d or 1w, found the text "10m"
clock.in_state = "A B"              | 1:18: clock.in_state: expected a word without space, parenthesis or bar, found the text "A B"
clock.at_quit = "stop"              | 1:17: clock.at_quit: expected "keep" or "ask", found the text "stop"
search.case = "lower"               | 1:15: search.case: expected "ignore", "smart" or "exact", found the text "lower"
search.ignore_accents = 1           | 1:25: search.ignore_accents: expected true or false, found 1
refile.remember_recent = 1          | 1:26: refile.remember_recent: expected true or false, found 1
ical.horizon_days = 0               | 1:21: ical.horizon_days: expected a whole number from 1 to 3660, found 0
ical.horizon_days = 3661            | 1:21: ical.horizon_days: expected a whole number from 1 to 3660, found 3661
workspace.roots = ["org"]           | 1:20: workspace.roots[0]: expected an absolute path, or one that starts with ~/, found the text "org"
workspace.roots = ["~/a", "~b"]     | 1:27: workspace.roots[1]: expected an absolute path, or one that starts with ~/, found the text "~b"
workspace.include = ["*.org", "{a"] | 1:31: workspace.include[1]: not a glob pattern: "{a"
workspace.exclude = ["[a"]          | 1:22: workspace.exclude[0]: not a glob pattern: "[a"
workspace.archives = ["[a"]         | 1:23: workspace.archives[0]: not a glob pattern: "[a"
[[workspace.area]]/name = "a"/paths = ["{a"] | 3:10: workspace.area[0].paths[0]: not a glob pattern: "{a"
diagnostics.not_keywords = ["a b"]  | 1:29: diagnostics.not_keywords[0]: expected a word without space, parenthesis or bar, found the text "a b"
workspace.roots = [" "]             | 1:20: workspace.roots[0]: expected a text that is not empty, found the text " "
agenda.default_span = 0             | 1:23: agenda.default_span: expected a whole number, at least 1, found 0
view = [{ name = "V", block = [{ agenda = 0 }] }] | 1:43: view[0].block[0].agenda: expected a whole number, at least 1, found 0
view = [{ name = "V", block = [{ agenda = true }] }] | 1:43: view[0].block[0].agenda: expected "day", "week", "fortnight", "month" or "year", found true
calendar.default_view = "x"         | 1:25: calendar.default_view: expected "day", "days", "week", "month", "year" or "list", found the text "x"
calendar.days_count = 7             | 1:23: calendar.days_count: expected a whole number from 2 to 6, found 7
calendar.weekend_days = "sunday"    | 1:25: calendar.weekend_days: expected an array, found the text "sunday"
calendar.shade_weekends = 1         | 1:27: calendar.shade_weekends: expected true or false, found 1
calendar.week.show_weekends = "no"  | 1:31: calendar.week.show_weekends: expected true or false, found the text "no"
calendar.month.show_weekends = 0    | 1:32: calendar.month.show_weekends: expected true or false, found 0
calendar.hours.only_working_day = 9 | 1:35: calendar.hours.only_working_day: expected true or false, found 9
calendar.plan_query = " "           | 1:23: calendar.plan_query: expected a text that is not empty, found the text " "
calendar.hidden_calendars = [""]    | 1:30: calendar.hidden_calendars[0]: expected a text that is not empty, found the text ""
calendar.hours.lane_lines = 0       | 1:29: calendar.hours.lane_lines: expected a whole number from 1 to 20, found 0
calendar.hours.max_columns = 9      | 1:30: calendar.hours.max_columns: expected a whole number from 1 to 8, found 9
calendar.merge_duplicates = "no"   | 1:29: calendar.merge_duplicates: expected true or false, found the text "no"
calendar.reminders.late_days = 3661 | 1:32: calendar.reminders.late_days: expected a whole number from 0 to 3660, found 3661
calendar.reminders.late_days = -1  | 1:32: calendar.reminders.late_days: expected a whole number from 0 to 3660, found -1
calendar.list.days = 6              | 1:22: calendar.list.days: expected a whole number from 7 to 365, found 6
calendar.year.steps = 3             | 1:23: calendar.year.steps: expected an array, found 3
calendar.year.steps = [1, 2, 4]     | 1:23: calendar.year.steps: expected 4 whole numbers from 1 on, each greater than the one before
calendar.year.steps = [1, 2, 2, 7]  | 1:23: calendar.year.steps: expected 4 whole numbers from 1 on, each greater than the one before
calendar.year.steps = [0, 2, 4, 7]  | 1:23: calendar.year.steps: expected 4 whole numbers from 1 on, each greater than the one before
calendar.year.steps = [1, 2, 4, "x"] | 1:23: calendar.year.steps: expected 4 whole numbers from 1 on, each greater than the one before
calendar.entries.show = ["tag"]     | 1:26: calendar.entries.show[0]: expected "time" or "keyword", found the text "tag"
calendar.gestures.drag_step_minutes = 7 | 1:39: calendar.gestures.drag_step_minutes: expected 5, 10, 15, 20, 30 or 60, found 7
calendar.gestures.fine_step_minutes = "5" | 1:39: calendar.gestures.fine_step_minutes: expected 1, 5, 10 or 15, found the text "5"
agenda.log_mode = "closed"          | 1:19: agenda.log_mode: expected an array, found the text "closed"
agenda.diary_date_style = "french"  | 1:27: agenda.diary_date_style: expected "american", "european" or "iso", found the text "french"
[[agenda.holiday]]/name = "H"       | 1:1: agenda.holiday[0]: expected exactly one of date, float and easter
[[agenda.holiday]]/date = "12-25"   | 1:1: agenda.holiday[0].name: missing, expected a text that is not empty
[[agenda.holiday]]/name = "H"/date = "12-25"/easter = 1 | 1:1: agenda.holiday[0]: expected exactly one of date, float and easter
[[agenda.holiday]]/name = "H"/date = "12-32" | 3:8: agenda.holiday[0].date: expected a month and a day such as 12-25, found the text "12-32"
[[agenda.holiday]]/name = "H"/date = "02-30" | 3:8: agenda.holiday[0].date: expected a month and a day such as 12-25, found the text "02-30"
[[agenda.holiday]]/name = "H"/date = "1-1" | 3:8: agenda.holiday[0].date: expected a month and a day such as 12-25, found the text "1-1"
[[agenda.holiday]]/name = "H"/easter = 367 | 3:10: agenda.holiday[0].easter: expected a whole number from -366 to 366, found 367
[[agenda.holiday]]/name = "H"/easter = "x" | 3:10: agenda.holiday[0].easter: expected a whole number from -366 to 366, found the text "x"
[[agenda.holiday]]/name = "H"/float = 1 | 3:9: agenda.holiday[0].float: expected a table, found 1
[[agenda.holiday]]/name = "H"/float = { month = 13, weekday = "monday", rank = 1 } | 3:19: agenda.holiday[0].float.month: expected a whole number from 1 to 12, found 13
[[agenda.holiday]]/name = "H"/float = { month = 1, weekday = "lundi", rank = 1 } | 3:32: agenda.holiday[0].float.weekday: expected "monday", "tuesday", "wednesday", "thursday", "friday", "saturday" or "sunday", found the text "lundi"
[[agenda.holiday]]/name = "H"/float = { month = 1, weekday = "monday", rank = 0 } | 3:49: agenda.holiday[0].float.rank: expected a rank from 1 to 5, or from -1 to -5 counted from the end
[[agenda.holiday]]/name = "H"/float = { month = 1, weekday = "monday", rank = 6 } | 3:49: agenda.holiday[0].float.rank: expected a whole number from -5 to 5, found 6
[[agenda.holiday]]/name = "H"/float = { month = 1, rank = 1 } | 3:9: agenda.holiday[0].float.weekday: missing, expected "monday", "tuesday", "wednesday", "thursday", "friday", "saturday" or "sunday"
agenda.day_start_hour = 24          | 1:25: agenda.day_start_hour: expected a whole number from 0 to 23, found 24
agenda.day_end_hour = 25            | 1:23: agenda.day_end_hour: expected a whole number from 1 to 24, found 25
agenda.scheduled_past_days = -1      | 1:30: agenda.scheduled_past_days: expected a whole number from 0 to 10000, found -1
agenda.deadline_past_days = 10001    | 1:29: agenda.deadline_past_days: expected a whole number from 0 to 10000, found 10001
agenda.habit.past_days = -1          | 1:26: agenda.habit.past_days: expected a whole number from 0 to 10000, found -1
agenda.future_repeats = "all"        | 1:25: agenda.future_repeats: expected true, false or "next", found the text "all"
agenda.skip_scheduled_if_deadline_is_shown = "x" | 1:46: agenda.skip_scheduled_if_deadline_is_shown: expected true, false or "not-today", found the text "x"
agenda.skip_deadline_warning_if_scheduled = "x" | 1:45: agenda.skip_deadline_warning_if_scheduled: expected true, false, "pre-scheduled" or a number of days, found the text "x"
agenda.skip_deadline_warning_if_scheduled = -1 | 1:45: agenda.skip_deadline_warning_if_scheduled: expected a whole number from 0 to 10000, found -1
agenda.untimed_last = 1              | 1:23: agenda.untimed_last: expected true or false, found 1
agenda.time_in_headline = "x"        | 1:27: agenda.time_in_headline: expected true or false, found the text "x"
agenda.under_way_minutes = 0         | 1:28: agenda.under_way_minutes: expected a whole number from 1 to 1440, found 0
agenda.category_color.garden = ""    | 1:32: agenda.category_color.garden: expected a text that is not empty, found the text ""
notes.daily.carry_over_days = 0      | 1:31: notes.daily.carry_over_days: expected a whole number from 1 to 3660, found 0
notes.daily.carry_over_days = 3661   | 1:31: notes.daily.carry_over_days: expected a whole number from 1 to 3660, found 3661
notes.daily.preview_lines = 21       | 1:29: notes.daily.preview_lines: expected a whole number from 1 to 20, found 21
agenda.default_event_minutes = 0    | 1:32: agenda.default_event_minutes: expected a whole number from 1 to 1440, found 0
archive.location = "old.org"        | 1:20: archive.location: expected a file and a heading separated by ::, found the text "old.org"
reminder = [{ query = "q", before = ["1x"] }] | 1:38: reminder[0].before[0]: expected a duration such as 30min, 2h, 1d or 1w, found the text "1x"
reminder = [{ query = "q", all_day_at = "9:00" }] | 1:41: reminder[0].all_day_at: expected a time such as 09:00, found the text "9:00"
ical.output = "~/a.org"             | 1:15: ical.output: expected a file that is not an Org file, found the text "~/a.org"
safety.backup_keep_days = 0         | 1:27: safety.backup_keep_days: expected a whole number, at least 1, found 0
safety.backup_keep_count = 0        | 1:28: safety.backup_keep_count: expected a whole number, at least 1, found 0
lists.soon_days = 366               | 1:19: lists.soon_days: expected a whole number from 0 to 365, found 366
lists.soon_days = -1                | 1:19: lists.soon_days: expected a whole number from 0 to 365, found -1
lists.tags = "inherited"            | 1:14: lists.tags: expected "own", "all" or "none", found the text "inherited"
lists.dates = ["created"]           | 1:16: lists.dates[0]: expected "scheduled", "deadline" or "closed", found the text "created"
lists.default_sort = [""]           | 1:23: lists.default_sort[0]: expected a text that is not empty, found the text ""
command_palette.rows = 3            | 1:24: command_palette.rows: expected a whole number from 4 to 30, found 3
command_palette.rows = 31           | 1:24: command_palette.rows: expected a whole number from 4 to 30, found 31
command_palette.show = []           | 1:24: command_palette.show: expected at least one item
command_palette.show = ["files", "files"] | 1:34: command_palette.show[1]: the group "files" is named twice
edit.undo_levels = 19               | 1:20: edit.undo_levels: expected a whole number from 20 to 10000, found 19
edit.undo_levels = 10001            | 1:20: edit.undo_levels: expected a whole number from 20 to 10000, found 10001
edit.confirm_delete = false         | 1:23: edit.confirm_delete: expected "always", "with-children" or "never", found false
capture.asked_position = "ask"      | 1:26: capture.asked_position: expected "first-child", "last-child" or "by-date-desc", found the text "ask"
capture.recent_count = 21           | 1:24: capture.recent_count: expected a whole number from 0 to 20, found 21
capture.default_tags = ["a-b"]      | 1:25: capture.default_tags[0]: expected a tag: letters, digits, _, @, # or %, found the text "a-b"
capture.default_keyword = "A B"     | 1:27: capture.default_keyword: expected a word without space, parenthesis or bar, found the text "A B"
ui.font_scale = 0                   | 1:17: ui.font_scale: expected a number greater than 0, found 0
ui.font_scale = inf                 | 1:17: ui.font_scale: expected a number greater than 0, found Infinity
dates.format = "long"               | 1:16: dates.format: expected "text", "iso" or "numeric", found the text "long"
dates.clock = "12"                  | 1:15: dates.clock: expected "24h" or "12h", found the text "12"
dates.relative = "no"               | 1:18: dates.relative: expected true or false, found the text "no"
dates.past_days_counted = 366       | 1:27: dates.past_days_counted: expected a whole number from 0 to 365, found 366
dates.prefer_future = "time"        | 1:23: dates.prefer_future: expected true or false, found the text "time"
dates.start_on = "monday"           | 1:18: dates.start_on: expected "today" or "tomorrow", found the text "monday"
ui.fonts.interface = 1              | 1:22: ui.fonts.interface: expected a text, found 1
ui.fonts.editor_scale = 0.4         | 1:25: ui.fonts.editor_scale: expected a number from 0.5 to 3, found 0.4
ui.fonts.editor_scale = nan         | 1:25: ui.fonts.editor_scale: expected a number from 0.5 to 3, found NaN
ui.fonts.editor_line_spacing = -1   | 1:32: ui.fonts.editor_line_spacing: expected a number from 0 to 2, found -1
ui.fonts.page_line_spacing = 2.1    | 1:30: ui.fonts.page_line_spacing: expected a number from 0 to 2, found 2.1
shortcuts."" = "x"                  | 1:1: shortcuts."": expected as key a text that is not empty
refile.targets = [{ scope = "workspace", max_level = 0 }] | 1:54: refile.targets[0].max_level: expected a whole number, at least 1, found 0
view = [{ name = "V", key = "a b", block = [{ query = "q" }] }] | 1:29: view[0].key: expected one character or more, without space, found the text "a b"
""")
  void valueOutOfRule(String text, String expected) {
    assertErrors(text, expected);
  }

  // What must be there.

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
"""
[[workspace.area]]/paths = ["a"]    | 1:1: workspace.area[0].name: missing, expected a text that is not empty
[[workspace.area]]/name = "a"       | 1:1: workspace.area[0].paths: missing, expected a list, each item a text that is not empty
[[workspace.area]]/name = "a"/paths = [] | 3:9: workspace.area[0].paths: expected at least one item
workspace.roots = []                | 1:19: workspace.roots: expected at least one item
todo.sequence = []                  | 1:17: todo.sequence: expected at least one item
[[todo.sequence]]/active = ["A"]    | 1:1: todo.sequence[0].done: missing, expected a list, each item a word without space, parenthesis or bar
[[todo.sequence]]/done = []         | 2:8: todo.sequence[0].done: expected at least one item
[[tags.group]]                      | 1:1: tags.group[0].tags: missing, expected a list, each item a tag: letters, digits, _, @, # or %
[[property]]                        | 1:1: property[0].key: missing, expected a property name without space
[[property]]/key = "K"/type = "enum" | 1:1: property[0].values: missing, expected a list, each item a text that is not empty
[[view]]/name = "V"                 | 1:1: view[0].block: missing, expected at least one block
[[view]]/name = "V"/block = []      | 3:9: view[0].block: expected at least one item
[[view]]/[[view.block]]/query = "q" | 1:1: view[0].name: missing, expected a text that is not empty
[[view]]/name = "V"/[[view.block]]  | 3:1: view[0].block[0].query: missing, expected a text that is not empty
[[capture.template]]/target = { ask = true } | 1:1: capture.template[0].name: missing, expected a text that is not empty
[[capture.template]]/name = "T"     | 1:1: capture.template[0].target: missing, expected a table with one of file, datetree, selected and ask
[[notes.kind]]                      | 1:1: notes.kind[0].name: missing, expected a text that is not empty
[[ui.journal.section]]/query = "tag:a" | 1:1: ui.journal.section[0].name: missing, expected a text that is not empty
[[ui.journal.section]]/name = "A"   | 1:1: ui.journal.section[0].query: missing, expected a query as in the search field, such as todo:active
[[reminder]]                        | 1:1: reminder[0].query: missing, expected a text that is not empty
refile.targets = [{ max_level = 1 }] | 1:19: refile.targets[0].scope: missing, expected "workspace"
refile.targets = [{ scope = "workspace" }] | 1:19: refile.targets[0].max_level: missing, expected a whole number, at least 1
""")
  void missingValue(String text, String expected) {
    assertErrors(text, expected);
  }

  // Values that contradict each other.

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
"""
[[todo.sequence]]/active = ["A"]/done = ["A"] | 3:8: todo.sequence[0].done: the keyword "A" is declared twice
[[todo.sequence]]/done = ["A"]/[[todo.sequence]]/done = ["A"] | 4:8: todo.sequence[1].done: the keyword "A" is declared twice
priorities.highest = "1"            | 1:1: priorities: highest, lowest and default must be all letters or all numbers
priorities.highest = "C"            | 1:22: priorities.highest: C does not come before the lowest, C
priorities.default = "D"            | 1:22: priorities.default: D is not between A and C
[[property]]/key = "K"/[[property]]/key = "k" | 4:7: property[1].key: the property "k" is declared twice
[[notes.kind]]/name = "A"/[[notes.kind]]/name = " A " | 4:8: notes.kind[1].name: the kind of notes "A" is declared twice
[[ui.journal.section]]/name = "late"/query = "tag:a" | 2:8: ui.journal.section[0].name: "late" is the name of a part of orgami
[[ui.journal.section]]/name = "A"/query = "tag:a"/[[ui.journal.section]]/name = "A"/query = "tag:b" | 5:8: ui.journal.section[1].name: two parts have the name "A"
[[notes.kind]]/name = "A"/template = ["* {title}"] | 3:12: notes.kind[0].template: with notes.file_id = true, the template needs a line above its first heading
[[notes.kind]]/name = "A"/template = [] | 3:12: notes.kind[0].template: with notes.file_id = true, the template needs a line above its first heading
[[property]]/key = "K"/values = ["a"] | 3:10: property[0].values: only a property of type "enum" has a list of values
[agenda]/day_start_hour = 20/day_end_hour = 8 | 3:16: agenda.day_end_hour: the day ends at 8, not after its start at 20
[agenda]/day_start_hour = 20        | 2:18: agenda.day_start_hour: the day ends at 20, not after its start at 20
[[capture.template]]/name = "T"/target = {} | 3:10: capture.template[0].target: expected one of file, datetree, selected and ask
[[capture.template]]/name = "T"/target = { ask = true, file = "f" } | 3:10: capture.template[0].target: expected one of file, datetree, selected and ask
[[capture.template]]/name = "T"/target = { ask = false } | 3:18: capture.template[0].target.ask: expected true; leave the key out otherwise
[[capture.template]]/name = "T"/target = { selected = true, outline = [] } | 3:39: capture.template[0].target.outline: only a file and a date tree have an outline
""")
  void contradiction(String text, String expected) {
    assertErrors(text, expected);
  }

  // Warnings: the file applies.

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
"""
[[agenda.holiday]]/name = "H"/easter = 1/x = 1 | 4:1: agenda.holiday[0].x: unknown key, ignored
[[agenda.holiday]]/name = "H"/float = { month = 1, weekday = "monday", rank = 1, x = 1 } | 3:52: agenda.holiday[0].float.x: unknown key, ignored
colour = 1                          | 1:1: colour: unknown key, ignored
format.day_names = "tlh"            | 1:20: format.day_names: the names of the days are not known in this language: no date is written
[colours]/a = 1                     | 1:1: colours: unknown key, ignored
[log]/dome = "time"                 | 2:1: log.dome: unknown key, ignored
todo.words = 1                      | 1:1: todo.words: unknown key, ignored
todo.keyword.DONE.face = "x"        | 1:1: todo.keyword.DONE.face: unknown key, ignored
notes.daily.x = 1                   | 1:1: notes.daily.x: unknown key, ignored
[[view]]/name = "V"/x = 1/[[view.block]]/query = "q"/y = 1 | 3:1: view[0].x: unknown key, ignored; 6:1: view[0].block[0].y: unknown key, ignored
[[capture.template]]/name = "T"/target = { ask = true, x = 1 } | 3:24: capture.template[0].target.x: unknown key, ignored
[[notes.kind]]/name = "V"/x = 1     | 3:1: notes.kind[0].x: unknown key, ignored
refile.targets = [{ scope = "workspace", max_level = 1, x = 1 }] | 1:57: refile.targets[0].x: unknown key, ignored
ui.tabs = ["wiki", "x", "wiki"]     | 1:20: ui.tabs[1]: expected "journal", "agenda" or "wiki", found the text "x", ignored; 1:25: ui.tabs[2]: "wiki" is in the list already, ignored
calendar.weekend_days = ["sunday", "sun", "sunday"] | 1:36: calendar.weekend_days[1]: expected "monday", "tuesday", "wednesday", "thursday", "friday", "saturday" or "sunday", found the text "sun", ignored; 1:43: calendar.weekend_days[2]: "sunday" is in the list already, ignored
ui.header_views = ["Day"]           | 1:20: ui.header_views[0]: expected "day", "week", "month", "year", "list" or "day-note", found the text "Day", ignored
ui.status_items = ["safety"]        | 1:20: ui.status_items[0]: expected "file", "counts", "clock", "sync", "text-state" or "zoom", found the text "safety", ignored
ui.journal.done = ["clock", "x", "clock"] | 1:29: ui.journal.done[1]: expected "closed", "clock", "state" or "note", found the text "x", ignored; 1:34: ui.journal.done[2]: "clock" is in the list already, ignored
ui.journal.linked = ["x"]           | 1:22: ui.journal.linked[0]: expected "links", "dates", "mentions" or "changes", found the text "x", ignored
[[property]]/key = "Mood"/[notes.daily]/properties = ["mood", "Mood"] | 4:23: notes.daily.properties[1]: "Mood" is in the list already, ignored
ui.sidebar.month_marks = [1]        | 1:27: ui.sidebar.month_marks[0]: expected "entries" or "notes", found 1, ignored
ui.inspector.sections = ["title"]   | 1:26: ui.inspector.sections[0]: expected "state", "priority", "tags", "dates", "properties", "clock", "links", "log", "place" or "source", found the text "title", ignored
todo.keyword.TDOO.key = "t"         | 1:1: todo.keyword.TDOO: no sequence has this keyword
[todo.keyword]/TODO.key = "t"/DONE.key = "t" | 3:12: todo.keyword.DONE.key: already the selection key of "TODO"
[[view]]/name = "V"/[[view.block]]/query = "q"/columns = ["K"] | 5:12: view[0].block[0].columns[0]: no such property is declared
[[view]]/name = "V"/[[view.block]]/query = "q"/group_by = "property:K" | 5:12: view[0].block[0].group_by: no such property is declared
[[view]]/name = "V"/[[view.block]]/query = "q"/sum = "K" | 5:7: view[0].block[0].sum: no integer, decimal or duration property has this key
search.group_by = "property:K"      | 1:19: search.group_by: no such property is declared
clock.in_state = "X"                | 1:18: clock.in_state: no sequence has this keyword
clock.out_state = "X"               | 1:19: clock.out_state: no sequence has this keyword
notifications.quiet_hours = "22-7"  | 1:29: notifications.quiet_hours: expected two different times such as 22:00-07:00, found the text "22-7", ignored
notifications.quiet_hours = "22:00-24:00" | 1:29: notifications.quiet_hours: expected two different times such as 22:00-07:00, found the text "22:00-24:00", ignored
notifications.quiet_hours = "09:00-09:00" | 1:29: notifications.quiet_hours: expected two different times such as 22:00-07:00, found the text "09:00-09:00", ignored
dates.shortcuts = ["today", "monday", "today"] | 1:29: dates.shortcuts[1]: expected "today", "tomorrow", "weekend", "next-week" or "next-month", found the text "monday", ignored; 1:39: dates.shortcuts[2]: "today" is in the list already, ignored
capture.default_keyword = "X"       | 1:27: capture.default_keyword: no sequence has this keyword
capture.default_template = "T"      | 1:28: capture.default_template: no template has the name "T"
[[capture.template]]/name = "T"/target = { ask = true }/keyword = "X" | 4:11: capture.template[0].keyword: no sequence has this keyword
menu_bar.view = "V"                 | 1:17: menu_bar.view: no view has this name, the menu has the agenda of today
diagnostics.off = ["unknown-tag", "Unknown-Tag"] | 1:35: diagnostics.off[1]: there is no kind of notice "Unknown-Tag"
""")
  void doubtfulValue(String text, String expected) {
    assertProblems(Severity.WARNING, text, expected);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"..", "a/../..", "../n", "/a", "\\a", "C:\\a", "c:a", "a\\..\\..\\b", "./.."})
  void aKindOfNotesStaysInTheFoldersOfNotes(String directory) {
    List<PreferenceProblem> problems =
        reader.read("[[notes.kind]]\nname = \"A\"\ndirectory = '" + directory + "'").errors();
    assertEquals(1, problems.size());
    assertEquals("notes.kind[0].directory", problems.getFirst().path());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "a", "a/b", "a/../b", "./a", "a..b", "..a"})
  void aFolderBelowThemIsRight(String directory) {
    assertEquals(
        List.of(),
        reader.read("[[notes.kind]]\nname = \"A\"\ndirectory = '" + directory + "'").problems());
  }

  /** What is known in a list of words applies without the rest, in the order of the file. */
  @Test
  void theOtherWordsOfAListApply() {
    var ui =
        reader
            .read(
                "[ui]\ntabs = [\"wiki\", \"x\", \"journal\", \"wiki\"]\n"
                    + "header_views = []\nstatus_items = [\"x\"]\n")
            .preferences()
            .ui();
    assertEquals(
        List.of(InterfacePreferences.Tab.WIKI, InterfacePreferences.Tab.JOURNAL), ui.tabs());
    assertEquals(List.of(), ui.headerViews());
    assertEquals(List.of(), ui.statusItems());
    // There is a tab at least.
    assertEquals(
        InterfacePreferences.DEFAULTS.tabs(),
        reader.read("ui.tabs = [\"x\"]").preferences().ui().tabs());
  }

  /** What a kind does not say is as for the other notes, whose template is not refused here. */
  @Test
  void aKindOfNotesInheritsTheNameAndTheTemplate() {
    var read =
        reader.read(
            "[notes]\nnew_note_template = [\"* {title}\"]\nfile_name = \"n{slug}.org\"\n"
                + "[[notes.kind]]\nname = \"A\"\n");
    assertEquals(List.of(), read.problems());
    assertEquals(
        List.of(new NotePreferences.Kind("A", "", "n{slug}.org", List.of("* {title}"))),
        read.preferences().notes().kinds());
  }

  @Test
  void sumOfATextPropertyIsDoubtful() {
    assertProblems(
        Severity.WARNING,
        "[[property]]/key = \"K\"/[[view]]/name = \"V\"/block = [{ query = \"q\", sum = \"K\" }]",
        "5:31: view[0].block[0].sum: no integer, decimal or duration property has this key");
  }

  /** The clocked time is no property, and Org reads its name in any letter case. */
  @ParameterizedTest
  @ValueSource(strings = {"CLOCKSUM", "clocksum"})
  void sumOfTheClockedTimeNeedsNoProperty(String word) {
    String text = "[[view]]\nname = \"V\"\nblock = [{ query = \"q\", sum = \"" + word + "\" }]";

    assertEquals(List.of(), reader.read(text).problems());
  }

  // Syntax: the messages are the library's, the positions are checked.

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
"""
a =/b = 1        | 1:4
a = 1/a = 2      | 2:1
[a]/[a]          | 2:1
a = "x/b = 2     | 1:7
/a = 1 2         | 2:7
a = "é😀" x      | 1:10
""")
  void syntaxErrorIsPositioned(String text, String position) {
    List<PreferenceProblem> errors = reader.read(text.replace('/', '\n')).errors();

    assertEquals(position, errors.getFirst().line() + ":" + errors.getFirst().column());
    assertEquals("", errors.getFirst().path());
  }

  private void assertErrors(String text, String expected) {
    assertProblems(Severity.ERROR, text, expected);
  }

  private void assertProblems(Severity severity, String text, String expected) {
    // The home directory and globs need a slash of their own.
    String lines = text.replace('/', '\n').replace("~\n", "~/");
    List<PreferenceProblem> problems = reader.read(lines).problems();

    assertEquals(
        expected,
        problems.stream()
            .map(p -> p.line() + ":" + p.column() + ": " + p.path() + ": " + p.message())
            .collect(Collectors.joining("; ")));
    assertEquals(
        List.of(severity), problems.stream().map(PreferenceProblem::severity).distinct().toList());
  }
}
