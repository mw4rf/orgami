;; F09. A key with a space is refused.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-set-property
 :arguments ("My key" "x")
 :fails "Invalid property name: \"My key\""
 :unchanged t
 :profiles (org-defaults sample-preferences))
