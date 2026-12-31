;; F16. log.states_order_reversed = false: the line of the clock, then the record.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "log.states_order_reversed = false\nclock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.DOING]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
