;; F14. Two entries archived in turn: the blank line of the first one stays at its end and
;; another is added.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-archive-subtree)
         (:command org-archive-subtree :target "Run" :time "2024-03-01 09:00"))
 :profiles (org-defaults sample-preferences))
