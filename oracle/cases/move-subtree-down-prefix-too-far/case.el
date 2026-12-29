;; F12. Refused when there are fewer siblings than the prefix argument says; the entry does not go
;; part of the way.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-move-subtree-down
 :prefix 2
 :fails "Cannot move past superior level or buffer limit"
 :unchanged t
 :profiles (org-defaults sample-preferences))
