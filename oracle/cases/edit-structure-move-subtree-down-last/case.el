;; The last entry of its parent does not go down.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((eval-expression-debug-on-error nil))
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
 :fails "Cannot move past superior level or buffer limit"
 :profiles (org-defaults sample-preferences))
