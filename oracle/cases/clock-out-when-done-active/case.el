;; F16. Entering a state that is not done: the clock goes on.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("WAIT") :time "2024-02-29 15:12"))
 :profiles (org-defaults sample-preferences))
