;; F16. A cancelled note leaves the state and the clock.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :note cancel
 :settings "clock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.DOING]\nlog_enter = \"note\"\n"
 :profiles (org-defaults sample-preferences))
