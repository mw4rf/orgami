;; F06. Dates given: a schedule, then a deadline, then done: each new item goes first.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-schedule :arguments (nil "2024-03-05"))
         (:command org-deadline :arguments (nil "2024-03-10"))
         (:command org-todo :arguments ("DONE")))
 :settings "log.done = \"time\""
 :profiles (org-defaults sample-preferences))
