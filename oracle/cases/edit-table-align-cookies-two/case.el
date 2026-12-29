;; M8-T10. org-table-align: The first cookie of a column counts, wherever it stands.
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
