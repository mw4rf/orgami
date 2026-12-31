;; F16. clock.out_when_done = false and a clock that is stopped after the entry was done.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:12")
         (:command org-clock-out :time "2024-02-29 15:20"))
 :settings "clock.out_when_done = false\nclock.out_state = \"WAIT\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
