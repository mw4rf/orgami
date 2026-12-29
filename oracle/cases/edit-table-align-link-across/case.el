;; M8-T10. org-table-align: A link with a bar in its description: its hidden parts are in two cells.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-align))
                    (insert "<!>")))
 :profiles (org-defaults))
