;; In a set of types with two done states, from the first of them.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((org-use-fast-todo-selection nil))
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
 :unchanged t
 :profiles (org-defaults sample-preferences))
