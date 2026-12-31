;; F16. clock.in_state on an entry that is done takes CLOSED away.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "log.done = \"time\"\nclock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
