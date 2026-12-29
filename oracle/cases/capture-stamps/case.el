;; F11. The time stamps that Org's templates %t, %T, %u and %U write.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-capture-templates (("z" "Test" entry (file+olp "target.org" "Plan") "* New\n%t %T %u %U" :immediate-finish t))))
 :command org-capture
 :arguments (nil "z")
 :profiles (org-defaults sample-preferences))
