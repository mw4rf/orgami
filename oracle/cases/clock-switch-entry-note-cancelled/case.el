;; F16. #+STARTUP: lognoteclock-out: clocking in elsewhere asks for the note of the clock that stops.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :target "Run" :time "2024-02-29 15:12" :note cancel))
 :profiles (org-defaults sample-preferences))
