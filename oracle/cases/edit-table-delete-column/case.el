;; M8-T10. org-table-delete-column: The column goes; the caret is in the one that takes its place.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-delete-column))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
