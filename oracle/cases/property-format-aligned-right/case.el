;; F09. format.property_format with the key aligned to the right and the value padded: the white
;; space at both ends goes.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-set-property
 :arguments ("Effort" "1:00")
 :settings "format.property_format = \"%12s %-20s\""
 :profiles (org-defaults sample-preferences))
