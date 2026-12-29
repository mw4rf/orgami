;; F16. Entering a done state with a mark: the clock is stopped and the record goes above it.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:12"))
 :settings "log.into_drawer = \"LOGBOOK\""
 :profiles (org-defaults sample-preferences))
