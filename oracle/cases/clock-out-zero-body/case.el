;; F16. clock.remove_zero = true, log.clock_into_drawer = false: the line in the body is removed.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:05"))
 :unchanged t
 :settings "clock.remove_zero = true
log.clock_into_drawer = false"
 :profiles (org-defaults sample-preferences))
