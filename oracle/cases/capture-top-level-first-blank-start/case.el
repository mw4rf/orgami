;; F11. Blank lines at the start of the file: auto leaves one.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\" }"
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
