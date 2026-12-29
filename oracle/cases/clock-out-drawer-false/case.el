;; F16. The same without drawer.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :settings "log.clock_into_drawer = false"
 :profiles (org-defaults sample-preferences))
