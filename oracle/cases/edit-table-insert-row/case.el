;; M8-T10. org-table-insert-row: An empty row above, the caret in its first cell.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-insert-row))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
