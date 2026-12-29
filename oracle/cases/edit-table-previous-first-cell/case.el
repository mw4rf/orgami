;; M8-T10. org-table-previous-field: In the first cell the table is aligned, then Emacs says that there is no cell before.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (condition-case nil (call-interactively (quote org-table-previous-field))
                      (user-error nil))
                    (insert "<!>")))
 :profiles (org-defaults))
