;; F16. The record of the change of clock.out_state goes above the line of the clock.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :settings "clock.out_state = \"WAIT\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.WAIT]\nlog_enter = \"time\"\n"
 :profiles (org-defaults sample-preferences))
