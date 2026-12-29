;; M8-T10. org-table-next-field: A cell without a space is jumped over: Emacs steps out of it when it looks for a formula.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-next-field))
                    (insert "<!>")))
 :profiles (org-defaults))
