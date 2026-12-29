;; M8-T10. org-table-next-row: A new last row before the rule that ends the table: no reference changes.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-next-row))
                    (insert "<!>")))
 :profiles (org-defaults))
