;; The repeater and the warning stay.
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
        (call-interactively (quote org-timestamp))
      (insert "<!>"))))
 :input "C-a C-k 2024-03-05 SPC 9:30 RET"
 :profiles (org-defaults sample-preferences))
