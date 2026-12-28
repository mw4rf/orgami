;; F03. org-priority-up on the highest priority removes the cookie; again, it gives the lowest.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-priority-up)
         (:target "Swim" :command org-priority-up)
         (:target "Swim" :command org-priority-up))
 :profiles (org-defaults sample-preferences))
