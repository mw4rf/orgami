;; F16. Durations are in hours, never in days.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-03-04 23:59"))
 :profiles (org-defaults sample-preferences))
