;; F14. blank_before_new_entry = always: a blank line before each new headline of the tree, none
;; before the entry.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-archive-subtree
 :settings "format.blank_before_new_entry = \"always\"
archive.location = \"archive.org::datetree/\""
 :profiles (org-defaults sample-preferences))
