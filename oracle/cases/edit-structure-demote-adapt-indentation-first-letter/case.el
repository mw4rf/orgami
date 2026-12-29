;; The caret before the first letter of an indented line.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.adapt_indentation = true"
 :command eval-expression
 :arguments
 ((progn
    (goto-char (point-min))
    (search-forward "<!>")
    (delete-char -3)
    (font-lock-ensure)
    (unwind-protect
        (call-interactively (quote org-demote-subtree))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
