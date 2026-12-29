;; F11. blank_before_new_entry = always: year, month and day are created before another headline.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.blank_before_new_entry = \"always\"
[[capture.template]]
key = \"z\"
name = \"Test\"
target = { datetree = \"target.org\" }"
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
