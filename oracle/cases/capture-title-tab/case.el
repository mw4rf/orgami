;; F11. A tab in the title becomes spaces, counted from the start of the line before the shift.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-capture-templates
              (("z" "Test" entry (file+olp "target.org" "Plan") "* a	b
Text." :immediate-finish t :prepend t))))
 :command org-capture
 :arguments (nil "z")
 :profiles (org-defaults sample-preferences))
