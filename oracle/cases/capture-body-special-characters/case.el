;; F11. Percent signs, backslashes and quotes of text and properties are written as they are.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }
 body = \"100% %U %? %^{x} \\\\%t \\\\ \\\"q\\\"\\nsecond 5%\"
 properties = { K = \"%U 100%\" }"
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
