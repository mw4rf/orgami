;; F16. log.repeat = none and a clock that starts: LAST_REPEAT is not written, as no clock is there yet.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "clock.in_state = \"DONE\"\nlog.repeat = \"none\""
 :profiles (org-defaults sample-preferences))
