;; F16. clock.remove_zero: the line goes away, and the state changes.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out))
 :settings "clock.remove_zero = true\nclock.out_state = \"WAIT\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.WAIT]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
