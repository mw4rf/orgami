;; F16. Twenty seconds that cross a minute count as one minute: the duration is that between the
;; written times.
(:time "2024-02-29 14:05:50"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:06:10"))
 :profiles (org-defaults sample-preferences))
