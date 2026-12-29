;; F11. blank_before_new_entry = always at the end of a file that ends in a blank line: it is
;; deleted and none is added.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.blank_before_new_entry = \"always\"
[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\" }
position = \"last-child\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
