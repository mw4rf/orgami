;; Runs of the agenda family (oracle/README.md).  Data, never evaluated.
;; A run without :now dumps the entries, a run with :now the agenda of :days days from :first.
;; A source without a run for its entries is read under org-defaults.
(
 ;; Fixtures
 (:source "fixtures/demo/demo.org" :profile sample-preferences)
 (:source "fixtures/demo/demo.org" :profile sample-preferences
  :now "2026-12-28 09:00" :first "2026-11-16" :days 100)
 (:source "fixtures/demo/demo.org" :name "all-done" :profile org-defaults
  :now "2026-12-28 09:00" :first "2026-11-16" :days 100)
 (:source "fixtures/demo/demo.org" :name "planning-in-body" :profile sample-preferences
  :now "2025-06-17 09:00" :first "2025-06-14" :days 10)

 ;; Settings of the file
 (:source "todo-replaces-profile.org" :profile sample-preferences)
 (:source "tag-inheritance.org" :name "exclude" :profile org-defaults
  :settings "tags.exclude_from_inheritance = [\"secret\", \"b\"]")
 (:source "tag-inheritance.org" :name "no-inheritance" :profile org-defaults
  :settings "tags.inherit = false")
 (:source "property-inheritance.org" :profile org-defaults
  :properties ("Owner" "Effort" "Drawer" "Add")
  :settings "[[property]]\nkey = \"Owner\"\ninherit = true\n[[property]]\nkey = \"Drawer\"\ninherit = true\n[[property]]\nkey = \"Add\"\ninherit = true\n[[property]]\nkey = \"Effort\"\ninherit = false")

 ;; Agenda
 (:source "scheduled.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-10" :days 14)
 (:source "scheduled.org" :name "skip-done" :profile org-defaults
  :settings "agenda.skip_scheduled_if_done = true"
  :now "2024-02-14 10:00" :first "2024-02-10" :days 14)
 (:source "deadlines.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-10" :days 36)
 (:source "deadlines.org" :name "skip-done" :profile org-defaults
  :settings "agenda.skip_deadline_if_done = true"
  :now "2024-02-14 10:00" :first "2024-02-10" :days 8)
 (:source "deadlines.org" :name "warning-5" :profile org-defaults
  :settings "agenda.deadline_warning_days = 5"
  :now "2024-02-14 10:00" :first "2024-02-14" :days 1)
 (:source "deadlines.org" :name "warning-0" :profile org-defaults
  :settings "agenda.deadline_warning_days = 0"
  :now "2024-02-14 10:00" :first "2024-02-14" :days 1)
 (:source "timestamps.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-12" :days 6)
 (:source "timestamps.org" :name "skip-done" :profile org-defaults
  :settings "agenda.skip_timestamp_if_done = true"
  :now "2024-02-14 10:00" :first "2024-02-12" :days 6)
 (:source "timestamp-places.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "planning-in-body.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-10" :days 14)
 (:source "planning-in-body.org" :name "skip-done" :profile org-defaults
  :settings "agenda.skip_scheduled_if_done = true\nagenda.skip_deadline_if_done = true"
  :now "2024-02-14 10:00" :first "2024-02-10" :days 14)
 (:source "hidden.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "hidden-by-file-tag.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "repeaters.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-01-29" :days 42)
 (:source "calendar-edges.org" :profile org-defaults
  :now "2024-01-30 10:00" :first "2024-01-30" :days 400)
 (:source "calendar-edges.org" :name "from-the-past" :profile org-defaults
  :now "2025-03-01 10:00" :first "2024-01-30" :days 400)
 (:source "ranges.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-12" :days 6)
 (:source "ranges.org" :name "skip-done" :profile org-defaults
  :settings "agenda.skip_timestamp_if_done = true"
  :now "2024-02-14 10:00" :first "2024-02-14" :days 1)
 (:source "daylight-saving.org" :name "march-utc" :profile org-defaults
  :now "2024-03-31 23:30" :first "2024-03-29" :days 6)
 (:source "daylight-saving.org" :name "march-cet" :profile org-defaults
  :zone "CET-1CEST,M3.5.0,M10.5.0/3"
  :now "2024-03-31 23:30" :first "2024-03-29" :days 6)
 (:source "daylight-saving.org" :name "october-utc" :profile org-defaults
  :now "2024-10-27 00:30" :first "2024-10-25" :days 6)
 (:source "daylight-saving.org" :name "october-cet" :profile org-defaults
  :zone "CET-1CEST,M3.5.0,M10.5.0/3"
  :now "2024-10-27 00:30" :first "2024-10-25" :days 6)
 (:source "diary-sexps.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "log-mode.org" :profile org-defaults :log (closed)
  :now "2024-02-14 10:00" :first "2024-02-12" :days 3)

 ;; Added with the agenda engine (M2-T07, M2-T08)
 (:source "fixtures/synthetic/timestamp-forms.org" :profile org-defaults
  :now "2026-12-20 10:00" :first "2026-11-28" :days 40)
 (:source "deadlines.org" :name "warning-negative" :profile org-defaults
  :settings "agenda.deadline_warning_days = -5"
  :now "2024-02-14 10:00" :first "2024-02-14" :days 1)
 (:source "repeaters.org" :name "warning-0" :profile org-defaults
  :settings "agenda.deadline_warning_days = 0"
  :now "2024-02-19 10:00" :first "2024-02-17" :days 7)
 (:source "repeaters.org" :name "skip-done" :profile org-defaults
  :settings "agenda.skip_scheduled_if_done = true\nagenda.skip_deadline_if_done = true\nagenda.skip_timestamp_if_done = true"
  :now "2024-01-30 10:00" :first "2024-01-29" :days 14)
 (:source "repeaters-month-ends.org" :profile org-defaults
  :now "2023-01-31 10:00" :first "2023-01-28" :days 160)
 (:source "repeaters-month-ends.org" :name "leap-year" :profile org-defaults
  :now "2023-12-30 10:00" :first "2023-12-29" :days 130)
 (:source "repeaters-month-ends.org" :name "from-the-past" :profile org-defaults
  :now "2023-04-01 10:00" :first "2022-11-28" :days 200)
 (:source "repeaters-hours.org" :profile org-defaults
  :now "2024-02-17 10:00" :first "2024-02-13" :days 14)
 (:source "repeaters-hours.org" :name "future" :profile org-defaults
  :now "2024-02-10 10:00" :first "2024-02-13" :days 14)
 (:source "repeaters-daylight-saving.org" :name "march-utc" :profile org-defaults
  :now "2024-03-28 10:00" :first "2024-03-28" :days 7)
 (:source "repeaters-daylight-saving.org" :name "march-cet" :profile org-defaults
  :zone "CET-1CEST,M3.5.0,M10.5.0/3"
  :now "2024-03-28 10:00" :first "2024-03-28" :days 7)
 (:source "repeaters-daylight-saving.org" :name "october-utc" :profile org-defaults
  :now "2024-10-24 10:00" :first "2024-10-24" :days 7)
 (:source "repeaters-daylight-saving.org" :name "october-cet" :profile org-defaults
  :zone "CET-1CEST,M3.5.0,M10.5.0/3"
  :now "2024-10-24 10:00" :first "2024-10-24" :days 7)
 (:source "repeaters-ranges.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-05" :days 28)
 (:source "new-year-week.org" :profile org-defaults
  :now "2024-12-30 10:00" :first "2024-12-30" :days 7)
 (:source "several-timestamps.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-12" :days 5)
 (:source "timestamp-elements.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "title-times.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "sorting.org" :profile org-defaults :log (closed)
  :now "2024-02-14 10:00" :first "2024-02-13" :days 4)
 (:source "letter-case.org" :profile org-defaults :log (closed)
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "log-records.org" :profile org-defaults :log (closed clock state)
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "log-records.org" :name "without-log" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "diary-places.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "past-midnight.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-12" :days 6)
 (:source "repeaters-past-midnight.org" :profile org-defaults
  :now "2024-02-16 10:00" :first "2024-02-12" :days 21)
 (:source "repeaters-past-midnight.org" :name "future" :profile org-defaults
  :now "2024-02-10 10:00" :first "2024-02-12" :days 21)
 (:source "line-endings-crlf.org" :profile org-defaults :log (closed)
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
 (:source "line-endings-mixed.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)

 ;; The period of the built-in view Upcoming (M2-T09)
 (:source "fixtures/demo/demo.org" :name "upcoming" :profile sample-preferences
  :now "2027-02-10 09:00" :first "2027-02-10" :days 14)
 (:source "fixtures/demo/demo.org" :name "all-done-upcoming" :profile org-defaults
  :log (closed)
  :now "2026-11-16 09:00" :first "2026-11-16" :days 14)

 ;; The diary expressions that are plain data (M10-T20)
 (:source "diary-forms.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2023-07-01" :days 731)
 (:source "diary-forms.org" :name "european" :profile org-defaults
  :settings "agenda.diary_date_style = \"european\""
  :now "2024-02-14 10:00" :first "2023-07-01" :days 731)
 (:source "diary-forms.org" :name "iso" :profile org-defaults
  :settings "agenda.diary_date_style = \"iso\""
  :now "2024-02-14 10:00" :first "2023-07-01" :days 731)
 (:source "diary-texts.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-13" :days 9)
 (:source "diary-refused.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-14" :days 1)

 ;; What the calendar export of Org makes of them (M10-T20)
 (:source "diary-forms.org" :ical t :profile org-defaults
  :now "2024-02-14 10:00")
 (:source "diary-forms.org" :name "european" :ical t :profile org-defaults
  :settings "agenda.diary_date_style = \"european\""
  :now "2024-02-14 10:00")
 (:source "diary-forms.org" :name "iso" :ical t :profile org-defaults
  :settings "agenda.diary_date_style = \"iso\""
  :now "2024-02-14 10:00")
 (:source "diary-texts.org" :ical t :profile org-defaults
  :now "2024-02-14 10:00")

 ;; Habits (M10-T17)
 (:source "habits.org" :habits t :profile org-defaults
  :now "2024-02-14 10:00")
 (:source "habits.org" :name "narrow" :habits t :profile org-defaults
  :settings "agenda.habit.preceding_days = 5\nagenda.habit.following_days = 1"
  :now "2024-02-14 10:00")
 (:source "habits.org" :name "past-only" :habits t :profile org-defaults
  :settings "agenda.habit.preceding_days = 10\nagenda.habit.following_days = 0"
  :now "2024-02-14 10:00")
 (:source "habits.org" :name "oldest-first" :habits t :profile org-defaults
  :settings "agenda.habit.preceding_days = 3\nagenda.habit.following_days = 2\nlog.states_order_reversed = false"
  :now "2024-02-14 10:00")
 (:source "habits.org" :name "later" :habits t :profile org-defaults
  :now "2024-02-19 23:50")
 (:source "habits-many.org" :habits t :profile org-defaults
  :now "2024-02-14 10:00")
 (:source "habits-many.org" :name "narrow" :habits t :profile org-defaults
  :settings "agenda.habit.preceding_days = 7\nagenda.habit.following_days = 3"
  :now "2024-02-14 10:00")
 (:source "habits-refused.org" :habits t :profile org-defaults
  :now "2024-02-14 10:00")
 (:source "habits-listed.org" :profile org-defaults
  :now "2024-02-14 10:00" :first "2024-02-10" :days 12)
 (:source "habits-listed.org" :name "every-day" :profile org-defaults
  :settings "agenda.habit.only_for_today = false"
  :now "2024-02-14 10:00" :first "2024-02-10" :days 12)
 (:source "habits-listed.org" :name "all-today" :profile org-defaults
  :settings "agenda.habit.show_all_today = true"
  :now "2024-02-14 10:00" :first "2024-02-10" :days 12)
 (:source "habits-listed.org" :name "all-every-day" :profile org-defaults
  :settings "agenda.habit.show_all_today = true\nagenda.habit.only_for_today = false"
  :now "2024-02-14 10:00" :first "2024-02-10" :days 12)
 (:source "habits-listed.org" :name "skip-done" :profile org-defaults
  :settings "agenda.skip_scheduled_if_done = true"
  :now "2024-02-14 10:00" :first "2024-02-13" :days 3)
)
