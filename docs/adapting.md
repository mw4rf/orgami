# Adapting orgami to a way of working

This page builds one set of preferences, step by step. The example is invented: a library that lends
tools to its neighbours. Take the method, and put your own words in place of these.

The complete file is in the source code, with a folder of files that goes with it:
[`fixtures/second-sample`](../fixtures/second-sample/preferences.toml). Each key is explained in
[Configuration](configuration.md).

## Start from what you do

Write down, on paper, the answers to five questions:

1. Which states does a piece of work go through? These are the **keywords**.
2. What must be known about it, in figures or in dates? These are the **properties**.
3. Which lists do you look at, and when? These are the **views**.
4. What do you write down again and again? These are the **templates**.
5. Which of your files hold work, and which are for reading? These are the **areas**.

Add one thing at a time, and look at the window. orgami applies the file each time you save it. If
you make a mistake, it says on which line.

In the library, a tool is requested, booked, lent, and comes back. A tool that breaks goes to the
bench. There is also a handbook, which nobody has to do anything about.

## 1. The folder and its areas

```toml
[workspace]
roots = ["~/toolshed"]

[[workspace.area]]
name = "Front desk"
paths = ["desk/**"]

[[workspace.area]]
name = "Repair bench"
paths = ["workshop/**"]

[[workspace.area]]
name = "Handbook"
paths = ["handbook/**"]
agenda = false
```

The sidebar now has three groups. The dates of the handbook no longer appear in the views.

## 2. The keywords

A loan goes through steps, so it is a `sequence`. The work at the bench is of two kinds, and neither
leads to the other, so it is a `type`.

```toml
[[todo.sequence]]
type = "sequence"
active = ["REQUESTED", "BOOKED", "LENT"]
done = ["RETURNED", "DECLINED", "NEVER_BACK"]

[[todo.sequence]]
type = "type"
active = ["CHORE", "MEND"]
done = ["MENDED", "SCRAPPED"]

[todo.keyword.LENT]
color = "orange"
log_enter = "time"

[todo.keyword.DECLINED]
color = "gray"
log_enter = "note"

[todo.keyword.RETURNED]
key = "r"
requires = ["Wear"]

[todo.keyword.MEND]
key = "m"
color = "red"
```

`log_enter = "time"` records when a tool went out. `log_enter = "note"` asks why a loan was refused.
`requires` asks for a property, declared in step 4, before the
state changes: how worn is the tool that comes back? `key` is the letter that chooses the state while
the list of states is open. Give a colour to the states that must catch the eye, and leave the others
alone.

**Tell Emacs the same.** Otherwise `LENT` is only the first word of a title there:

```elisp
(setq org-todo-keywords
      '((sequence "REQUESTED" "BOOKED" "LENT(!)"
                  "|" "RETURNED" "DECLINED(@)" "NEVER_BACK")
        (type "CHORE" "MEND" "|" "MENDED" "SCRAPPED")))
```

You can also write the keywords at the top of the Org file, as `#+TODO:` lines. Both programs read
them there, and that file then uses those only.

## 3. Records

```toml
[log]
done = "time"
into_drawer = "HISTORY"
redeadline = "note"
```

A finished task gets its closing date. When a loan is made longer, orgami asks for the reason. The
records go into a drawer, out of the way. In Emacs: `org-log-done`, `org-log-into-drawer` and
`org-log-redeadline`.

An entry then looks like this:

```org
* LENT Long ladder
DEADLINE: <2026-03-14 Sat>
:HISTORY:
- State "LENT"       from "BOOKED"     [2026-03-07 Sat 10:05]
:END:
```

## 4. Properties with a type

```toml
[[property]]
key = "Tool_number"
label = "Tool number"
type = "integer"

[[property]]
key = "Deposit"
label = "Deposit paid"
type = "decimal"

[[property]]
key = "Wear"
label = "Wear and tear"
type = "enum"
values = ["like new", "scratched", "needs mending"]

[[property]]
key = "Bench_time"
label = "Time at the bench"
type = "duration"
```

The inspector shows these labels. It offers the three values of `Wear`, and refuses a deposit that is
not a number. In the file they stay ordinary properties, which Emacs reads and writes as before.

## 5. Views

One view for the desk, with what is due back and the money held. One for the bench, with the hours.

```toml
[[view]]
name = "Out on loan"

  [[view.block]]
  title = "Due back"
  query = "todo:LENT"
  group_by = "day"
  sort = ["deadline"]
  columns = ["Tool_number", "Deposit"]

  [[view.block]]
  title = "Deposits held"
  query = "todo:LENT"
  sum = "Deposit"

[[view]]
name = "Bench hours"

  [[view.block]]
  title = "Mended tools"
  query = "todo:MENDED"
  group_by = "category"
  columns = ["Bench_time"]
  sum = "Bench_time"
```

The easiest way to a new view is a search. Type the query in the search field (`Cmd-F`), look at the
results, then choose **Save Search…**. orgami adds the view at the end
of the file, and you can refine it there.

## 6. Templates

```toml
[capture]
position = "last-child"

[[capture.template]]
name = "New loan"
key = "n"
target = { file = "desk/loans.org", outline = ["Current loans"] }
keyword = "BOOKED"
deadline = "ask"
properties = { Deposit = "20.00" }

[[capture.template]]
name = "Broken tool"
key = "b"
target = { file = "workshop/bench.org", outline = ["Waiting for a hand"] }
keyword = "MEND"
scheduled = "today"

[[capture.template]]
name = "Visitor remark"
key = "v"
target = { datetree = "desk/visitors.org" }
```

`Cmd-N` now offers three templates. The files and their headings must exist: make them once, in
Emacs. "Visitor remark" files each remark under the year, the month and the day, and makes these
headings as needed.

## 7. Reminders and notes

```toml
[[reminder]]
query = "todo:LENT and dead:any"
before = ["2d"]
all_day_at = "10:30"

[notes]
roots = ["handbook"]

[notes.daily]
mode = "datetree"
datetree_file = "desk/visitors.org"
```

Two days before a tool is due, at half past ten, orgami says so in its window, if it is running. New
notes go into the handbook. The note of a day is that day in the book of visitors, and stands above
the list of the day.

## 8. Try it

1. Set `dry_run = true` under `[safety]`.
2. Choose **View > Show Notices**: it lists the warnings of the preferences, such as a keyword that no
   sequence has.
3. Go through one piece of work from the first state to the last.
4. Remove the dry run, and do the same with one real entry. Look at the file in Emacs.

## Rules of thumb

- Few keywords. If two states never lead to a different action, they are one state.
- A keyword says where the work stands. A tag says what it is about. A property holds a value.
- Change one thing in `preferences.toml`, and at once the same thing in Emacs.

## Not in this version yet

- The selection keys of tags and views, which the sample file also has. Those of states and templates
  work.
