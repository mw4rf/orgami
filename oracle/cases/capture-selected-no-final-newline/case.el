;; F11. selected = true, the entry ends the file without final newline.
(:time "2024-02-29 14:05"
 :target "Walk"
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { selected = true }"
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
