;; F16. clock.remove_zero = true, clocks in a drawer of their own.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:05"))
 :unchanged t
 :settings "clock.remove_zero = true
log.clock_into_drawer = \"CLOCKING\""
 :profiles (org-defaults sample-preferences))
