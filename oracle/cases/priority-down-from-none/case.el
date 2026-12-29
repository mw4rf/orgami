;; F03. org-priority-down on an entry without cookie gives the default priority, then the next one down.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-priority-down)
         (:command org-priority-down))
 :profiles (org-defaults sample-preferences))
