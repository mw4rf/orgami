;; F11. An empty title between a keyword and tags.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\", outline = [\"Plan\"] }
keyword = \"TODO\"
tags = [\"a\"]"
 :command org-capture
 :arguments (nil "z")
 :input "RET"
 :profiles (org-defaults sample-preferences))
