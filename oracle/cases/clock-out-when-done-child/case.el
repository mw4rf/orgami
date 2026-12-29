;; F16. Completing the parent: the clock of its child goes on.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in :target "Child")
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
