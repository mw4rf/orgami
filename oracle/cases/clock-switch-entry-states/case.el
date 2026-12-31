;; F16. Clocking in elsewhere gives the entry whose clock stops the state of clock.out_state.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :target "Run" :time "2024-02-29 15:12"))
 :settings "clock.in_state = \"DOING\"\nclock.out_state = \"WAIT\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
