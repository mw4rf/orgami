;; F16. clock.in_state on an entry without a state.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "clock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
