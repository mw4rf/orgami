;; F11. At the top level the tags are not aligned: they are one space after the title.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\" }
tags = [\"a\", \"b\"]"
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
