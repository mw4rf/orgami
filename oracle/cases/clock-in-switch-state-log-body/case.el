;; F16. Without drawer for either, the record is above the line of the clock.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "log.into_drawer = \"\"\nlog.clock_into_drawer = false\nclock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.DOING]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
