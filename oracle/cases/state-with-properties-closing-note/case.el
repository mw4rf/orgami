;; F01. The completion asks for a note.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-todo :arguments ("DONE") :note "All of it."))
 :settings "log.done = \"note\""
 :profiles (org-defaults sample-preferences))
