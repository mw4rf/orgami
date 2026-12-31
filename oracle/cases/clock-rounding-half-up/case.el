;; F16. clock.rounding_minutes = 10: the same half of the hour, the other way.
(:time "2024-02-29 14:35"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 16:25"))
 :settings "clock.rounding_minutes = 10"
 :profiles (org-defaults sample-preferences))
