;; F11. An empty title after a keyword.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\", outline = [\"Plan\"] }
keyword = \"TODO\""
 :command org-capture
 :arguments (nil "z")
 :input "RET"
 :profiles (org-defaults sample-preferences))
