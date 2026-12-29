;; M8-T10. org-table-move-column-right: A row that does not have the second column: Emacs leaves its cell where it is.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-move-column-right))
                    (insert "<!>")))
 :profiles (org-defaults))
