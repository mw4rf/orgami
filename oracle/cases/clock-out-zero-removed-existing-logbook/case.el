;; F16. The same in a logbook that has a note: only the line is removed.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:05"))
 :unchanged t
 :settings "clock.remove_zero = true"
 :profiles (org-defaults sample-preferences))
