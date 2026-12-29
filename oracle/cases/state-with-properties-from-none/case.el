;; F01. An entry without a state gets a property and its first one.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-todo :arguments ("TODO")))
 :profiles (org-defaults sample-preferences))
