;; F16. clock.rounding_minutes = 60: the end may be to come.
(:time "2024-02-29 14:20"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:40"))
 :settings "clock.rounding_minutes = 60"
 :profiles (org-defaults sample-preferences))
