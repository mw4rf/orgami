;; F01. The entry repeats: LAST_REPEAT goes after the properties that were set before.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-todo :arguments ("DONE")))
 :profiles (org-defaults sample-preferences))
