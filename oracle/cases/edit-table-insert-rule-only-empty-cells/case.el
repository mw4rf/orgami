;; M8-T10. org-table-insert-hline: A row of cells without a space gives another one, no rule.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-insert-hline))
                    (insert "<!>")))
 :profiles (org-defaults))
