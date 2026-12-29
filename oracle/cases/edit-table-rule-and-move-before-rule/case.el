;; M8-T10. org-table-hline-and-move: Before a rule a new row between the two.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-hline-and-move))
                    (insert "<!>")))
 :profiles (org-defaults))
