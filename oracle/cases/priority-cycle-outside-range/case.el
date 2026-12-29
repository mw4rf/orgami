;; F03. From a cookie outside the range, one step into it is written, any other removes the cookie.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-priority-up)
         (:target "Swim" :command org-priority-up)
         (:target "Run" :command org-priority-down)
         (:target "Row" :command org-priority-down)
         (:target "Read" :command org-priority-up))
 :profiles (org-defaults sample-preferences))
