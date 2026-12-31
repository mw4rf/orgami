;; F16. Clocking in the entry that is running changes nothing, whatever its state.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("WAIT") :time "2024-02-29 15:00")
         (:command org-clock-in :time "2024-02-29 15:12"))
 :settings "clock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
