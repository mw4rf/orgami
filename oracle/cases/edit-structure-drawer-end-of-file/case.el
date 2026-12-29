;; At the end of a text, after its final newline.
(:time "2024-02-29 14:05"
 :target nil
 :command eval-expression
 :arguments
 ((progn
    (goto-char (point-min))
    (search-forward "<!>")
    (delete-char -3)
    (font-lock-ensure)
    (unwind-protect
        (call-interactively (quote org-insert-drawer))
      (insert "<!>"))))
 :input "NOTES RET"
 :profiles (org-defaults sample-preferences))
