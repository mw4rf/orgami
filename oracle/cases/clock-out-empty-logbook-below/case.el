;; F16. Clocking out also deletes another empty logbook of the entry.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
