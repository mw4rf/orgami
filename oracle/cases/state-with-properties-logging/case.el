;; F01. LOGGING set before is heeded by the change of state.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("LOGGING" "nil"))
         (:command org-todo :arguments ("DONE")))
 :settings "log.done = \"time\""
 :profiles (org-defaults sample-preferences))
