;; F16. clock.rounding_minutes = 5: the nearest multiple is to come, so that the start is one
;; before it.
(:time "2024-02-29 14:08"
 :target "Walk"
 :command org-clock-in
 :settings "clock.rounding_minutes = 5"
 :profiles (org-defaults sample-preferences))
