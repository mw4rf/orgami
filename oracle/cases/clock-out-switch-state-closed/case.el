;; F16. clock.out_state completes the entry with log.done = time.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :settings "log.done = \"time\"\nclock.out_state = \"DONE\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
