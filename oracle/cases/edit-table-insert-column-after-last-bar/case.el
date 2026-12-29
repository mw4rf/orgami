;; M8-T10. org-table-insert-column: From after the last bar: a new last column.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-insert-column))
                    (insert "<!>")))
 :profiles (org-defaults))
