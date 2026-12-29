;; M8-T10. org-table-next-row: A new row before a rule: Emacs shifts the references to the rows below.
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
