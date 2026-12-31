;; F16. clock.rounding_minutes = 7: multiples start again at each hour.
(:time "2024-02-29 13:58"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:59"))
 :settings "clock.rounding_minutes = 7"
 :profiles (org-defaults sample-preferences))
