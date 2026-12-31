;; F16. clock.remove_zero = true: a clock of a minute stays.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:06"))
 :settings "clock.remove_zero = true"
 :profiles (org-defaults sample-preferences))
