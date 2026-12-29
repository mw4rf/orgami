;; F03. A lower-case cookie is outside any range: up and down remove it.
(:time "2024-02-29 14:05"
 :target "[#a] Walk"
 :steps ((:command org-priority-up)
         (:target "[#b] Swim" :command org-priority-down))
 :profiles (org-defaults sample-preferences))
