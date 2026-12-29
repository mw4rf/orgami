;; A name with a space is refused.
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
        (call-interactively (quote org-insert-drawer))
      (insert "<!>"))))
 :input "my SPC notes RET"
 :fails "Invalid drawer name"
 :unchanged t
 :profiles (org-defaults sample-preferences))
