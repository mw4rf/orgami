;; M8-T10. org-table-hline-and-move: A rule below and the first cell after it.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-hline-and-move))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
