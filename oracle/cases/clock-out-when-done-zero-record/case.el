;; F16. clock.remove_zero = true: the same with a record of the state.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE")))
 :settings "clock.remove_zero = true
log.into_drawer = \"LOGBOOK\""
 :profiles (org-defaults sample-preferences))
