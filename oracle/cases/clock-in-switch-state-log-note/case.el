;; F16. The note of the change of clock.in_state goes above the line of the clock.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :note "Sunny."
 :settings "clock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.DOING]\nlog_enter = \"note\"\n"
 :profiles (org-defaults sample-preferences))
