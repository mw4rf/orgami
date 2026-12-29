;; M8-T10. org-return: The same before the first bar.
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
