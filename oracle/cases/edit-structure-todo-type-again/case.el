;; In a set of types, the same command again: to the next type.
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
    (setq this-command (quote org-todo))
    (setq last-command (quote org-todo))
    (unwind-protect
        (progn (call-interactively (quote org-todo))
             (run-hooks (quote post-command-hook)))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
