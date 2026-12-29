;; F16. Clocking out completes the line: two hyphens, the end, and the duration.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
