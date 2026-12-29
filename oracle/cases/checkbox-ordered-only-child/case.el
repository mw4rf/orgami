;; F18. ORDERED: the only child of an item cannot be unchecked while a later box is checked, as
;; its parent comes before it.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "C|hild"
 :command org-toggle-checkbox
 :fails "Checkbox blocked because of unchecked box at line 5"
 :unchanged t
 :profiles (org-defaults sample-preferences))
