;; F11. What looks like a cookie in the text is replaced too.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-capture-templates
              (("z" "Test" entry (file+olp "target.org" "Plan") "* New
Half [50%] of [1/2]." :immediate-finish t :prepend t))))
 :command org-capture
 :arguments (nil "z")
 :profiles (org-defaults sample-preferences))
