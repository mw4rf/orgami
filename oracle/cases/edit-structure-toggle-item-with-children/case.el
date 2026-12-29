;; The items below it stay a list, indented as they are.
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
        (call-interactively (quote org-toggle-heading))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
