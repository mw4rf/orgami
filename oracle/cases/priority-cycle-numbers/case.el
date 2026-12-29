;; F03. Up and down with priorities that are numbers.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-priority-down)
         (:target "Swim" :command org-priority-up))
 :settings "priorities.highest = \"1\"
priorities.lowest = \"20\"
priorities.default = \"5\""
 :profiles (org-defaults sample-preferences))
