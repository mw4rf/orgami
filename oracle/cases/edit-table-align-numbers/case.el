;; M8-T10. org-table-align: What counts as a number: exponents, times, percentages, other bases, nan and inf in any case; no comma, no unit.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments ((progn (goto-char (point-min))
                    (search-forward "<!>")
                    (delete-char -3)
                    (font-lock-ensure)
                    (call-interactively (quote org-table-align))
                    (insert "<!>")))
 :profiles (org-defaults))
