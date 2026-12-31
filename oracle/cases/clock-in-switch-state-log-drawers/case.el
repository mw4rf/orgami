;; F16. Records and clocks go in drawers of their own.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "log.into_drawer = \"NOTES\"\nlog.clock_into_drawer = \"CLOCKS\"\nclock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.DOING]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
