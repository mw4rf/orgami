;; F16. The running clock is in another file: both files change.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :file "target.org" :target "Run" :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
