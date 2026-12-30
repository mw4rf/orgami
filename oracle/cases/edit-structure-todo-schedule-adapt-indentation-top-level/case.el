;; Scheduled right after the first keyword, for another day than today: format.adapt_indentation = true at the top level.
(:time "2024-03-02 14:05"
 :target nil
 :settings "format.adapt_indentation = true"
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
             (run-hooks (quote post-command-hook))
             (org-schedule nil "2024-02-29"))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
