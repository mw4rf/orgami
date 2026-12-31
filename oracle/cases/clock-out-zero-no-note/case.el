;; F16. clock.remove_zero = true, log.clock_out_note = true: no note is asked for a line that is
;; removed.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:05"))
 :unchanged t
 :settings "clock.remove_zero = true
log.clock_out_note = true"
 :profiles (org-defaults sample-preferences))
