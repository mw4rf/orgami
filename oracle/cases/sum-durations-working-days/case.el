;; M13-T12. Days of 8 hours and weeks of 5 days change the units d and w, and the days of a total; a month and a year stay.
(:time "2024-02-29 14:05"
 :target "Garden"
 :steps ((:command org-duration-set-regexps)
         (:command org-dblock-update :at "#+BEGIN|: columnview"))
 :settings "format.duration_display = \"d h:mm\"\ndurations.hours_per_day = 8\ndurations.days_per_week = 5"
 :profiles (org-defaults))
