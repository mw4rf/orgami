;; An entry that has one keeps it.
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
 :unchanged t
 :profiles (org-defaults sample-preferences))
