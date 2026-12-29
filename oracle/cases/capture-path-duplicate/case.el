;; F11. Two headings match the outline: refused, nothing written.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }"
 :command org-capture
 :arguments (nil "z")
 :input ""
 :fails "Heading not unique on level 1: Plan"
 :unchanged t
 :profiles (org-defaults sample-preferences))
