;; The caret when a date of closing and a record are written: afterproperties.
(:time "2024-02-29 14:05"
 :target nil
 :settings "log.done = \"time\"
log.into_drawer = \"LOGBOOK\""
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
 :profiles (org-defaults sample-preferences))
