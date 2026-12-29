;; F16. The unfinished clock is in another file, answered K 30: both files change.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :file "target.org" :target "Run" :arguments ("TODO"))
         (:command org-clock-in :input "K 30 RET"))
 :profiles (org-defaults sample-preferences))
