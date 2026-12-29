;; F21. Emacs asks before it creates the directory of the new file.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"sub/new.org\" }"
 :command org-capture
 :arguments (nil "z")
 :input "New RET y"
 :profiles (org-defaults sample-preferences))
