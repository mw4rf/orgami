;; F16. Clocking in elsewhere stops the running clock at the same minute.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :target "Run" :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
