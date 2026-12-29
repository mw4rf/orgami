;; F16. Completing a repeating entry stops its clock.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
