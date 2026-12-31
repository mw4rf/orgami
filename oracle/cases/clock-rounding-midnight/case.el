;; F16. clock.rounding_minutes = 15: the start falls on the day before.
(:time "2024-03-01 00:00"
 :target "Walk"
 :command org-clock-in
 :settings "clock.rounding_minutes = 15"
 :profiles (org-defaults sample-preferences))
