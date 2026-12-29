;; M8-T10. org-table-previous-field: From the first cell of a row to the last of the row above.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-previous-field))
                    (insert "<!>")))
 :profiles (org-defaults))
