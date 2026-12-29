;; F16. The same in a logbook that has a note: only the line is removed.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:05"))
 :variables ((org-clock-out-remove-zero-time-clocks t))
 :unchanged t
 :profiles (org-defaults sample-preferences))
