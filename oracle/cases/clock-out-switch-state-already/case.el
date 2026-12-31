;; F16. An entry that has the state of clock.out_state already.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :settings "clock.out_state = \"WAIT\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.WAIT]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
