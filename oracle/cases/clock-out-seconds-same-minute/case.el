;; F16. Fifty-eight seconds within one minute count as nothing.
(:time "2024-02-29 14:05:01"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 14:05:59"))
 :profiles (org-defaults sample-preferences))
