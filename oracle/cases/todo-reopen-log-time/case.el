;; F01. Leaving a done state removes CLOSED, and the planning line when nothing else is on it.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("TODO")
 :settings "log.done = \"time\""
 :profiles (org-defaults sample-preferences))
