;; F16. org-clock-in-switch-to-state changes the keyword.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "[[todo.sequence]]\nactive = [\"TODO\", \"DOING\"]\ndone = [\"DONE\"]"
 :variables ((org-clock-in-switch-to-state "DOING"))
 :profiles (org-defaults sample-preferences))
