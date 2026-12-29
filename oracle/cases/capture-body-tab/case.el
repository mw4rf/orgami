;; F11. Tabs of the text become spaces, up to the next multiple of eight columns.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }
 body = \"a\\tb\\n\\tc\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
