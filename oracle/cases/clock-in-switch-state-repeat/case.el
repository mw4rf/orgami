;; F16. clock.in_state is a done state of an entry that repeats: its date moves, and the clock starts.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "clock.in_state = \"DONE\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
