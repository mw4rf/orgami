;; F16. clock.in_state is no keyword of the file: Emacs fails and starts no clock.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "clock.in_state = \"DOING\"\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :fails "State `DOING' not valid in this file"
 :unchanged t
 :profiles (org-defaults sample-preferences))
