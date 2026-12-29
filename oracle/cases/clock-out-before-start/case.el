;; F16. An end before the start gives a wrong duration: one hour five minutes backwards is
;; written -2:55.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 13:00"))
 :profiles (org-defaults sample-preferences))
