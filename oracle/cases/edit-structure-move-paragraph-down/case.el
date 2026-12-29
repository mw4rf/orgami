;; A paragraph passes the one below, the blank lines stay.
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
        (call-interactively (quote org-metadown))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
