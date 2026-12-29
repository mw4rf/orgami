;; At the start of a line of text the drawer goes above it.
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
        (call-interactively (quote org-insert-drawer))
      (insert "<!>"))))
 :input "NOTES RET"
 :profiles (org-defaults sample-preferences))
