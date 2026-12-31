;; F16. A note of the clock and one of the state: Emacs asks for the first only.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12" :note "Rainy."))
 :settings "log.clock_out_note = true\nclock.out_state = \"WAIT\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n[todo.keyword.WAIT]\nlog_enter = \"note\"\n"
 :profiles (org-defaults sample-preferences))
