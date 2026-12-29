;; F01. LOGGING set after comes too late: the record is there.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("DONE"))
         (:command org-set-property :arguments ("LOGGING" "nil")))
 :settings "log.done = \"time\""
 :profiles (org-defaults sample-preferences))
