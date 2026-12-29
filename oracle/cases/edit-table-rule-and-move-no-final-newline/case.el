;; M8-T10. org-table-hline-and-move: The last line has no newline: Emacs writes the rule at the end of the row, then fails.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (condition-case nil (call-interactively (quote org-table-hline-and-move))
                      (user-error nil))
                    (insert "<!>")))
 :profiles (org-defaults))
