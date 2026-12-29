;; F21. blank_before_new_entry = always: the new file starts with a blank line.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.blank_before_new_entry = \"always\"
 [[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"new.org\" }"
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
