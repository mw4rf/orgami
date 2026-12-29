;; M8-T10. org-table-move-column-right: The same after org-table-align: every row has the column.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (org-table-align)
                    (call-interactively (quote org-table-move-column-right))
                    (insert "<!>")))
 :profiles (org-defaults))
