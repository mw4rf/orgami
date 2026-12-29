;; F11. scheduled = ask: the date given.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }
 scheduled = \"ask\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET 2024-03-04 RET"
 :profiles (org-defaults sample-preferences))
