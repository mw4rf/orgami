;; M8-T10. org-table-move-row-down: The row changes places with the one below.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-move-row-down))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
