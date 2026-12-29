;; Before the first headline: the drawer of the file, at its top.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments
 ((progn
    (goto-char (point-min))
    (search-forward "<!>")
    (delete-char -3)
    (font-lock-ensure)
    (unwind-protect
        (org-insert-property-drawer)
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
