;; F16. An entry that has the state of clock.in_state already: only the line of the clock.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "clock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.DOING]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
