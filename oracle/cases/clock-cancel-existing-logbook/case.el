;; F16. Cancelling leaves the rest of the logbook.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-cancel :time "2024-02-29 15:12"))
 :unchanged t
 :profiles (org-defaults sample-preferences))
