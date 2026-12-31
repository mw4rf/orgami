;; F16. clock.rounding_minutes = 10: of two multiples that are as near, the even one.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:15"))
 :settings "clock.rounding_minutes = 10"
 :profiles (org-defaults sample-preferences))
