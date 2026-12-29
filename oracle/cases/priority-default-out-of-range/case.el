;; F03. Up without cookie is refused when the default of the file is outside its range.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-priority-up
 :arguments nil
 :fails "The default can not be set, see `org-priority-default' why"
 :unchanged t
 :profiles (org-defaults sample-preferences))
