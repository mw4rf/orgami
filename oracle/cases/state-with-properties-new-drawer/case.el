;; F01. Two properties, then a done state: the drawer goes under the planning line that CLOSED makes.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-set-property :arguments ("Label" "two words"))
         (:command org-todo :arguments ("DONE")))
 :settings "log.done = \"time\""
 :profiles (org-defaults sample-preferences))
