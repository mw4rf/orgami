;; Before the first headline there is nothing to change.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-use-fast-todo-selection nil)(eval-expression-debug-on-error nil))
 :command eval-expression
 :arguments
 ((progn
    (goto-char (point-min))
    (search-forward "<!>")
    (delete-char -3)
    (font-lock-ensure)
    (unwind-protect
        (progn (call-interactively (quote org-todo))
             (run-hooks (quote post-command-hook)))
      (insert "<!>"))))
 :fails "Before first headline at position 1 in buffer input.org"
 :unchanged t
 :profiles (org-defaults sample-preferences))
