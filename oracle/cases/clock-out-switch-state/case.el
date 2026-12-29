;; F16. org-clock-out-switch-to-state changes the keyword, with its own logging.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :variables ((org-clock-out-switch-to-state "DONE"))
 :profiles (org-defaults sample-preferences))
