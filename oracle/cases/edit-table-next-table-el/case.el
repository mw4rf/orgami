;; M8-T10. org-cycle: A table of table.el: the Tab key of Org does nothing.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-cycle))
                    (insert "<!>")))
 :unchanged t
 :profiles (org-defaults))
