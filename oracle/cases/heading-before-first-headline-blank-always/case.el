;; F11. blank_before_new_entry = always and no blank line there: Emacs writes the heading at the
;; end of the line above, which is no headline then.
(:time "2024-02-29 14:05"
 :target nil
 :command org-insert-heading-respect-content
 :type "New"
 :settings "format.blank_before_new_entry = \"always\""
 :profiles (org-defaults sample-preferences))
