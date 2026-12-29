;; A change that wants a note.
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
        (call-interactively (quote org-todo))
      (insert "<!>"))))
 :note "Done it"
 :profiles (org-defaults sample-preferences))
