;; F03. org-priority-up on an entry without cookie gives the default priority, then the next one
;; up.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-priority-up)
         (:command org-priority-up))
 :profiles (org-defaults sample-preferences))
