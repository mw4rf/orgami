;; M8-T10. org-table-align: Columns as wide as their widest cell, numbers to the right, the rule redrawn; the caret goes to the start of its cell.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-align))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
