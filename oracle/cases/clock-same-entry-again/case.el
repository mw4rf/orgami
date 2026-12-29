;; F16. Clocking in the entry that is running changes nothing.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
