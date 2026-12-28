;; F01. Leaving a done state does not touch a CLOSED in the body.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("TODO")
 :settings "log.done = \"time\""
 :profiles (org-defaults sample-preferences))
