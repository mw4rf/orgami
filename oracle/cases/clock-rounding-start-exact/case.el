;; F16. clock.rounding_minutes = 5: a multiple that is exactly now is not in the past.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "clock.rounding_minutes = 5"
 :profiles (org-defaults sample-preferences))
