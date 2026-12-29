;; F11. Keyword, priority, title and tags.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-capture-templates
              (("z" "Test" entry (file+olp "target.org" "Plan") "* TODO [#A] New :a:" :immediate-finish t :prepend t))))
 :command org-capture
 :arguments (nil "z")
 :profiles (org-defaults sample-preferences))
