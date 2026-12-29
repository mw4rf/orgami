;; F11. Blank lines at the start of the text and trailing spaces stay; blank lines at its end
;; go.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }
 body = \"\\n\\nText.  \\n\\nMore.\\n\\n\\n\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
