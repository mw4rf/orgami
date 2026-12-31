;; F16. log.repeat = none and a clock that stops: LAST_REPEAT is written.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :settings "clock.out_state = \"DONE\"\nlog.repeat = \"none\""
 :profiles (org-defaults sample-preferences))
