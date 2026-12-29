;; F16. Cancelling also deletes a logbook that was there and empty.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-cancel :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
