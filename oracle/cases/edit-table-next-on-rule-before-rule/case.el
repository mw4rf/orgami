;; M8-T10. org-table-next-field: From a rule followed by the last one: a new row between them.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-next-field))
                    (insert "<!>")))
 :profiles (org-defaults))
