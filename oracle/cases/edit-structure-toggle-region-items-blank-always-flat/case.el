;; With a blank line wanted before new entries, items of one depth.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.blank_before_new_entry = \"always\""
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
        (call-interactively (quote org-toggle-heading))
      (when (and mark-active (not deactivate-mark))
        (save-excursion (goto-char (mark t)) (insert "<@>")))
      (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
