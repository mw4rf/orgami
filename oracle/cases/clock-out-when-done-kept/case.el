;; F16. org-clock-out-when-done = nil: the clock goes on.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:12"))
 :variables ((org-clock-out-when-done nil))
 :profiles (org-defaults sample-preferences))
