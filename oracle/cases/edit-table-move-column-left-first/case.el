;; M8-T10. org-table-move-column-left: The first column stays.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (condition-case nil (call-interactively (quote org-table-move-column-left))
                      (user-error nil))
                    (insert "<!>")))
 :unchanged t
 :profiles (org-defaults))
