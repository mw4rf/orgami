;; F16. The same with a record of each change: Emacs forgets that of the entry whose clock stops.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :target "Run" :time "2024-02-29 15:12"))
 :settings "clock.in_state = \"DOING\"\nclock.out_state = \"WAIT\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.DOING]\nlog_enter = \"time\"\n[todo.keyword.WAIT]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
