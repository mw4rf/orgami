;; M8-T10. org-table-kill-row: The row goes; the caret stays in its column.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-kill-row))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
