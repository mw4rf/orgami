;; M8-T10. org-table-move-column-left: The column changes places with the one before; the caret goes with it.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-move-column-left))
                    (insert "<!>")))
 :profiles (org-defaults sample-preferences))
