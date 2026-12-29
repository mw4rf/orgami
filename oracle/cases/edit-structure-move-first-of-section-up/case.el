;; The first paragraph under a planning line and a drawer does not pass a headline.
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
        (call-interactively (quote org-metaup))
      (insert "<!>"))))
 :fails "Cannot drag element backward"
 :unchanged t
 :profiles (org-defaults sample-preferences))
