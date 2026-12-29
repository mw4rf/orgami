;; The first level does not go up.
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
        (call-interactively (quote org-do-promote))
      (insert "<!>"))))
 :fails "Cannot promote to level 0.  UNDO to recover if necessary"
 :unchanged t
 :profiles (org-defaults sample-preferences))
