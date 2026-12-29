;; F03. org-priority-down on the lowest priority removes the cookie; again, it gives the highest.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-priority-down)
         (:command org-priority-down))
 :profiles (org-defaults sample-preferences))
