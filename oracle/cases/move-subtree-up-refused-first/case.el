;; F12. Refused when there is no previous sibling.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-move-subtree-up
 :fails "Cannot move past superior level or buffer limit"
 :unchanged t
 :profiles (org-defaults sample-preferences))
