;; The entry above ends in a blank line, the one that moves has no final newline.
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
        (call-interactively (quote org-metaup))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
