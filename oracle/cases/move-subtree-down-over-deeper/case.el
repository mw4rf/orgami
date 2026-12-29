;; F12. Refused when the next headline of the parent is of a higher level, although it has the
;; same parent.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-move-subtree-down
 :fails "Cannot move past superior level or buffer limit"
 :unchanged t
 :profiles (org-defaults sample-preferences))
