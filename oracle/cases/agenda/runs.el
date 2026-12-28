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
)
