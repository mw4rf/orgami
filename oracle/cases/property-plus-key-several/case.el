;; F09. The key A+ when the entry has several: Emacs fails and writes nothing.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-set-property
 :arguments ("A+" "4")
 :fails "Wrong type argument: characterp, \"2\""
 :unchanged t
 :profiles (org-defaults sample-preferences))
