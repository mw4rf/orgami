;; M8-T10. org-ctrl-c-ret: The keys C-c RET do the same.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-ctrl-c-ret))
                    (insert "<!>")))
 :profiles (org-defaults))
