;; F16. Cancelling does not put back the clock lines that clocking in had moved.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-cancel :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
