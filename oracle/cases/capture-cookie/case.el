;; F11. A captured entry with a keyword: the cookie of the parent is updated and its tags
;; realigned.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan [0/1]\"] }
 keyword = \"TODO\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
