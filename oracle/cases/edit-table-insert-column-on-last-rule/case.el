;; M8-T10. org-table-insert-column: From a rule without row below, only the caret moves.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (condition-case nil (call-interactively (quote org-table-insert-column))
                      (user-error nil))
                    (insert "<!>")))
 :profiles (org-defaults))
