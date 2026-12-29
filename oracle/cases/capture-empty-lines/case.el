;; F11. :empty-lines 1 of Org: a blank line on both sides. No preference exists for it.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-capture-templates (("z" "Test" entry (file+olp "target.org" "Plan") "* New" :immediate-finish t :empty-lines 1))))
 :command org-capture
 :arguments (nil "z")
 :profiles (org-defaults sample-preferences))
