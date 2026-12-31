;; F16. clock.rounding_minutes = 5: the clock that runs is stopped by starting another.
(:time "2024-02-29 14:07"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :target "Run" :time "2024-02-29 15:13"))
 :settings "clock.rounding_minutes = 5"
 :profiles (org-defaults sample-preferences))
