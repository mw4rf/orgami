;; Scheduled right after the first keyword, for another day than today: a record of the change, the caret at the start of the text.
(:time "2024-03-02 14:05"
 :target nil
 :settings "log.into_drawer = \"LOGBOOK\""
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
