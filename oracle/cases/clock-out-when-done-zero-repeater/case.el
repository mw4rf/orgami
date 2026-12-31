;; F16. clock.remove_zero = true: completing a repeating entry whose only clock did not last.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE")))
 :settings "clock.remove_zero = true
log.repeat = \"none\""
 :profiles (org-defaults sample-preferences))
