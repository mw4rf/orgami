;; F11. blank_before_new_entry = always uses the blank line that is there and adds one after the
;; new heading.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-insert-heading-respect-content
 :type "New"
 :settings "format.blank_before_new_entry = \"always\""
 :profiles (org-defaults sample-preferences))
