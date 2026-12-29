;; F11. adapt_indentation at the top level: nothing is indented.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.adapt_indentation = true
[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\" }
tags = [\"a\"]
scheduled = \"today\"
properties = { K = \"v\", A = \"\" }
body = \"Text.\\n  - item\\n\\n        eight\\n      six\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
