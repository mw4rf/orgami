;; F11. The parent given by ID.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-agenda-files ("~/oracle/target.org"))
             (org-capture-templates (("z" "Test" entry (id "p") "* New" :immediate-finish t :prepend t))))
 :command org-capture
 :arguments (nil "z")
 :profiles (org-defaults sample-preferences))
