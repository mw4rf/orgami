;; F16. Cancelling a clock below an empty drawer also deletes that drawer.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-cancel :time "2024-02-29 15:12"))
 :settings "log.clock_into_drawer = false"
 :profiles (org-defaults sample-preferences))
