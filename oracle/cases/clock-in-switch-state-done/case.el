;; F16. clock.in_state is a done state: the clock starts on the entry that it completes.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "log.done = \"time\"\nclock.in_state = \"DONE\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
