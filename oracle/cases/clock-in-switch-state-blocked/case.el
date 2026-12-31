;; F16. An entry that has to wait keeps its state and its clock starts.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "clock.in_state = \"DONE\"\n[todo]\nenforce_dependencies = true\n[[todo.sequence]]\nactive = [\"TODO\", \"DOING\", \"WAIT\"]\ndone = [\"DONE\", \"GONE\"]\n"
 :profiles (org-defaults sample-preferences))
