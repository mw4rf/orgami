;; F16. A title that begins with the word of clock.in_state counts as that state for Emacs: no keyword.
(:time "2024-02-29 14:05"
 :target "Doing Walk"
 :command org-clock-in
 :settings "clock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
