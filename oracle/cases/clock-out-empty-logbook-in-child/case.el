;; F16. Clocking out also deletes the empty logbook of a child.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
