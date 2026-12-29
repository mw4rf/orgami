;; M8-T10. org-return: At the end of a line the Enter key starts a line, as elsewhere.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-return))
                    (insert "<!>")))
 :profiles (org-defaults))
