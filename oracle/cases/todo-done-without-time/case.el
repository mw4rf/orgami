;; F01. log.done_with_time = false: CLOSED has the date only.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("DONE")
 :settings "log.done = \"time\"
log.done_with_time = false"
 :profiles (org-defaults sample-preferences))
