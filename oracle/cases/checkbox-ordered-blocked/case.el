;; F18. ORDERED: an item cannot be checked while an earlier one is unchecked.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "T|wo"
 :command org-toggle-checkbox
 :fails "Checkbox blocked because of unchecked box at line 5"
 :unchanged t
 :profiles (org-defaults sample-preferences))
