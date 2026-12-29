;; There is no entry above.
(:time "2024-02-29 14:05"
 :target nil
 :variables ((eval-expression-debug-on-error nil))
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
    (setq this-command (quote org-metaup))
    (setq deactivate-mark nil)
    (unwind-protect
        (call-interactively (quote org-metaup))
      (when (and mark-active (not deactivate-mark))
        (save-excursion (goto-char (mark t)) (insert "<@>")))
      (insert "<!>"))))
 :fails "Cannot move past superior level or buffer limit"
 :unchanged t
 :profiles (org-defaults sample-preferences))
