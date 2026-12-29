;; The entry with its children passes the one above; the caret stays in the title.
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
        (call-interactively (quote org-metaup))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
