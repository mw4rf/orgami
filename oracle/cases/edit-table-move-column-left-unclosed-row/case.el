;; M8-T10. org-table-move-column-left: A last cell without a bar: Emacs moves nothing in its row.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-move-column-left))
                    (insert "<!>")))
 :profiles (org-defaults))
