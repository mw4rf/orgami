# Other calendars

orgami can show what other calendars hold beside your entries:

| Source | What it is | Where |
|---|---|---|
| **Calendar of the system** | The events of the Calendar application of macOS, with every account that it has | macOS on Apple Silicon |
| **Reminders of the system** | The reminders of the Reminders application of macOS | macOS on Apple Silicon |
| **Calendars by address** | A calendar that a service or a person publishes at an address | Every system |
| **Calendar files** | Files in the format iCalendar (`.ics`), and folders of them | Every system |

All are off at first, and each is on its own: none needs another.

They are **only read**. orgami never adds, changes or deletes an event, and never ticks a reminder. It sends
nothing but the request for an address. What it shows is no entry of yours: it is not in your files
and not in the calendar export.

orgami asks for no account and no password. The system keeps its own calendars in step with your accounts, and
orgami reads what the system has. To see the calendar of an account, add the account to the system, or use the
address that your calendar service gives for it.

## Turn them on

**Preferences… > Calendar > Other calendars** has a card for each source. The same in
[`preferences.toml`](configuration.md#calendar-calendar):

```toml
[calendar]
system_events = true
system_reminders = true
ics = ["~/calendars/home", "~/work.ics"]

[[calendar.subscription]]
url = "https://example.org/team.ics"
name = "Team"
color = "#3366cc"
```

## What macOS asks

macOS keeps events and reminders behind a permission each, so there are two questions: one for the calendars, one
for the reminders. macOS calls the first "full access", its name for reading them.

- The question comes when you turn the source on in the window, never when orgami starts. If it was not answered,
  a notice and the panel Calendars have the button **Ask for Access**.
- **If you allow it**, the events or the reminders appear.
- **If you refuse**, that source shows nothing and a notice says so. Everything else goes on as before.
- **To change your answer**, open **System Settings > Privacy & Security**, then **Calendars** or **Reminders**. If
  nothing changes in orgami then, start it again.
- **After an update**, macOS may take orgami for another application, because it is not signed by a registered
  developer. It may ask again, or you may have to allow it again in System Settings.
- **A development run** (`./og run`) cannot ask: only the packaged application can.

In a [dry run](safety.md#the-dry-run), neither is read.

## A calendar by its address

Many calendar services publish a calendar at an address that ends in `.ics`, often in the settings of that
calendar, under a name such as "secret address" or "public link". Give it to orgami under **Calendars by address**.

- The address starts with `https://`. One that starts with `webcal://` is read as `https://`.
- `http://` is refused unless the subscription has `allow_http = true`. Nothing is encrypted there: whoever is on
  the way can read the calendar, and change what you see.
- An address with a user name or a password in it is refused.
- It is read every hour. `refresh_minutes` changes that, from 5 minutes to a week (10080). It is also read when the
  computer wakes up, and with **View > Refresh Calendars**.
- The request goes through the proxy that the system is set to use. It says that it comes from orgami, and its
  version. It has no cookie and nothing about you, but the server sees your network address, as with any page.
- Up to 20 MB are read, and a server has one minute to answer.

**The address is a secret.** Such an address often has a key in it: whoever knows it can read the calendar. orgami
keeps it in `preferences.toml` and nowhere else, in clear. If you share that file, or put it in a repository that
others can read, you share the calendar. orgami never writes an address in its log or in a message, and the
preferences hide what comes after the name of the server while you are not typing there.

**When the address is not reached**, orgami shows the last copy that it has, and tries again after 1, 5 and 15
minutes, then every hour. The panel says since when. After a day, a notice says it too, with the reason and the
button **Try Again**. A calendar that was never read has the notice at once.

## Choose what is shown

The panel **Calendars** lists every calendar and every list of reminders, each with its colour and a box:

- in the sidebar, as the group Calendars, while a source is on;
- with the button Calendars at the top of the calendar and of the Agenda;
- with **View > Calendars…**

A click or the space bar hides a calendar, or shows it again. **View > Show Other Calendars** hides all of them for
a while, and is remembered.

The panel writes the names that it hides in `calendar.hidden_calendars`. `calendar.system_calendars` does the
contrary: if it has names, only those are shown. Both are about all the sources, the lists of reminders too. If two
accounts have a calendar of the same name, write the account before it:

```toml
[calendar]
hidden_calendars = ["Birthdays", "Office/Home"]
```

`"Birthdays"` stands for every calendar of that name, `"Office/Home"` for the calendar Home of the account Office.
Calendar files and calendars by address have no account.

## Events

Events are in the day, the week, the month and the list of the calendar, and in the lists of days, such as Today.
The year does not have them: it counts your entries. `calendar.events_in_lists = false` takes them out of the lists,
`calendar.all_day_events = false` leaves out those of whole days.

They are hatched and have an outline. A click, or Enter, shows the title, the time, the place, the calendar and its
account, the notes (twelve lines at most) and the address. No command applies to them, and they cannot be moved.

## Reminders of the system

They are not the [reminders of orgami](using.md#reminders), which announce your entries. They come from the
Reminders application of macOS, and from the tasks (`VTODO`) in calendar files and in calendars by address.

- A hollow circle in the colour of the list marks them. It is no box: a reminder is ticked in its own application.
- **With a time**, they are in the hours. **With a day only**, they stand above the hours. Both are in the lists of
  days, and in the Journal under **Reminders of the system** (`"system_reminders"` in `ui.journal.parts`).
- **Late**: one that is not done is also on today, for 30 days after its own day. `calendar.reminders.late_days`
  changes that; `0` never shows it there.
- **Done**: not shown, unless `calendar.reminders.show_done` is true. They are then struck through, on the day on
  which they were due.
- **View > Show System Reminders** opens a page with all that are not done, list by list, those without a date last.

A click, or Enter, shows when it is due, its list, its priority, its notes and its address.

## The same item in several calendars

An event or a reminder that several calendars hold is shown once, in the colour of the first of them. Where its
calendar is named, "+1" says that one more has it; a click names all of them.

Two events are the same if they have the same title, the same start and the same end, and both or neither last
whole days. Two reminders are the same if they have the same title, day and time, and both or neither are done. In a
title, capitals and the number of spaces do not count.

Two items of one calendar stay two, however alike, and nothing is ever joined with an entry of yours. If you hide
one of the calendars, the item stays, in the colour of the next. `calendar.merge_duplicates = false` shows
everything as often as it is there.

## Calendar files

`calendar.ics` names files and folders, for example those that a synchronisation tool such as vdirsyncer keeps.

- A folder stands for the `.ics` files directly in it, not for those of its folders: name each of them.
- orgami looks for changes every two seconds, and never writes to these files.
- A calendar has the name that its file gives, else that of the file. In a folder with one file for each event, it
  has the name of the folder.
- The file of [Export Calendar](git-and-export.md#export-calendar) is left out: its events are your entries. So is a
  calendar by address that is such an export.
- A notice names the files that cannot be read.

## What is kept on the disk

Of a calendar by address, orgami keeps the last copy, so that it is there without a network: in `calendars/` of
[its own folder](getting-started.md#where-orgami-keeps-its-own-files), a file `.ics` and a small file `.toml` that
says when it was read. Their names are twelve letters and digits that do not show the address. The copy has the text
of the calendar: treat it as you treat the calendar.

The copy goes when you remove the subscription. If the preferences have an error or cannot be read, no copy is
removed. In a dry run the address is read, but the copy is not changed.

Of the calendar and the reminders of the system, and of calendar files, orgami keeps nothing. No title, no name of a
calendar and no address goes into your files, the calendar export, the log or the diagnostics.

## What is not understood

Some of what a file or an address says can be out of the reach of orgami. It is counted, not hidden in silence:
**Check the Calendars** gives the numbers.

| Counted as | What is shown |
|---|---|
| Time zones | One that is neither known nor defined in a way orgami understands: the time is taken for that of your computer |
| Rules of repetition | An event whose repeats orgami does not follow: its first time only |
| Events without a readable date | Nothing |
| Reminders without a readable date | The reminder, without a date |
| Reminders that repeat | The reminder once, on the date that it has |

[Limitations](limitations.md) says which repeats are followed.

## If something is missing

**View > Check the Calendars** looks at each source, one after the other, and says what it finds. The button
**Check the Calendars** is also at the end of the page of the preferences. It asks the system for no permission, and
changes nothing.

There are five blocks: Calendar of the system, Reminders of the system, Calendar files, Calendars by address, and
What is shown. Each line has a mark:

| Mark | What it means |
|---|---|
| Passed | This step works |
| Failed | This step does not, and the line says why |
| Not run | The source is off, or a step before it failed |
| Running | No answer yet |

Read each block from the top: the first line that failed is the reason for those under it. Some answers:

- **Packaged application: no**: start the packaged application, not `./og run`.
- **Permission: refused**: allow it in System Settings, as [above](#what-macos-asks).
- **Permission: never asked**: choose **Ask for Access**.
- **Not reached since…**: the network, the server or the address; the line says which.
- **"Name 205"**, or another number: orgami asks macOS for many things by their names, and each has a number. This one
  is not known to your version of macOS, or gave no answer. The number tells the developers which.

**Copy the Report** copies the result in English. It has marks, numbers, dates and the version of the system, but no
title, no name of a calendar or an account, and no address: files and subscriptions are numbered. You can send it as
it is.

## Not in this version yet

- Writing to a calendar, or ticking a reminder.
- A calendar that asks for a user name and a password.
- The [limitations](limitations.md) of the calendars that are read.
