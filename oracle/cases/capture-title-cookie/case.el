;; F11. Cookies in the title of the new entry are filled.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\", outline = [\"Plan\"] }
tags = [\"a\"]"
 :command org-capture
 :arguments (nil "z")
 :input "New SPC [/] SPC [%] RET"
 :profiles (org-defaults sample-preferences))
