;; F16. clock.out_when_done = false: completing a repeating entry, the clock goes on.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:12"))
 :settings "clock.out_when_done = false"
 :profiles (org-defaults sample-preferences))
