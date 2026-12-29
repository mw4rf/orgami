;; M8-T10. org-table-insert-row: Emacs shifts the references of the formulas.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-insert-row))
                    (insert "<!>")))
 :profiles (org-defaults))
