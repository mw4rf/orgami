;; F11. Tags on the year, a keyword on the month and words after the day do not prevent finding
;; them.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { datetree = \"target.org\" }"
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
