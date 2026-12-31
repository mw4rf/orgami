;; F16. clock.remove_zero = true, clock.rounding_minutes = 5: what counts is the rounded length.
(:time "2024-02-29 14:06"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:07"))
 :unchanged t
 :settings "clock.remove_zero = true
clock.rounding_minutes = 5"
 :profiles (org-defaults sample-preferences))
