;; F11. scheduled = ask, empty answer: today.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }
 scheduled = \"ask\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET RET"
 :profiles (org-defaults sample-preferences))
