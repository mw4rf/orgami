;; With adapted indentation, at the start of the entry.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.adapt_indentation = true"
 :command eval-expression
 :arguments
 ((progn
    (transient-mark-mode 1)
    (goto-char (point-min))
    (search-forward "<@>")
    (delete-char -3)
    (push-mark (point) t t)
    (goto-char (point-min))
    (search-forward "<!>")
    (delete-char -3)
    (font-lock-ensure)
    (setq deactivate-mark nil)
    (unwind-protect
        (call-interactively (quote org-insert-drawer))
      (when (and mark-active (not deactivate-mark))
        (save-excursion (goto-char (mark t)) (insert "<@>")))
      (insert "<!>"))))
 :input "NOTES RET"
 :profiles (org-defaults sample-preferences))
