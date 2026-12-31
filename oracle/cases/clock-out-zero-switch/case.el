;; F16. clock.remove_zero = true: starting another clock removes the one that did not last.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-in :target "Run"))
 :settings "clock.remove_zero = true"
 :profiles (org-defaults sample-preferences))
