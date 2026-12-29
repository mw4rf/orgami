;; M8-T10. org-table-insert-column: An empty column takes the place of the one of the caret.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-insert-column))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
