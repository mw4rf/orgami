;; F11. An empty title between a keyword and tags, at the top level.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\" }
keyword = \"TODO\"
tags = [\"a\"]"
 :command org-capture
 :arguments (nil "z")
 :input "RET"
 :profiles (org-defaults sample-preferences))
