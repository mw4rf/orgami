;; F16. clock.remove_zero = true: entering a done state removes the clock that did not last.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE")))
 :settings "clock.remove_zero = true"
 :profiles (org-defaults sample-preferences))
