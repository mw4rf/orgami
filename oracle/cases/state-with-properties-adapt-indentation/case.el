;; F01. Everything that is new is indented under the title.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-todo :arguments ("DONE")))
 :settings "format.adapt_indentation = true"
 :profiles (org-defaults sample-preferences))
