;; F01. A property without a value gets one at its place, then the state changes.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-todo :arguments ("DONE")))
 :profiles (org-defaults sample-preferences))
