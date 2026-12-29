;; F16. An unfinished clock written by hand, with a foreign day name, that org-clock-in-resume takes
;; up: the start stays as it is.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in :input "i")
         (:command org-clock-out :time "2024-02-29 15:12"))
 :variables ((org-clock-in-resume t))
 :profiles (org-defaults sample-preferences))
