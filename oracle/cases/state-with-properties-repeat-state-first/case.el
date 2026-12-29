;; F01. The other order leaves other bytes: the property goes after LAST_REPEAT.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("DONE"))
         (:command org-set-property :arguments ("Effort" "1:00")))
 :profiles (org-defaults sample-preferences))
