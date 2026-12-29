;; F11. Target file+headline of Org: a heading that does not exist is created at the end of the
;; file, which had no final newline. Templates of orgami refuse instead.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-capture-templates (("z" "Test" entry (file+headline "target.org" "Plan") "* New" :immediate-finish t))))
 :command org-capture
 :arguments (nil "z")
 :profiles (org-defaults sample-preferences))
