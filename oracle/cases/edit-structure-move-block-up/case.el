;; A block moves as a whole, the caret in it.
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
        (call-interactively (quote org-drag-element-backward))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
