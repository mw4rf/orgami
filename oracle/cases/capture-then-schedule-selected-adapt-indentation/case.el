;; F11 then F05. A captured task is scheduled by the command: under the selected entry with format.adapt_indentation = true.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.adapt_indentation = true
[[capture.template]]
key = \"z\"
name = \"Test\"
target = { selected = true }
keyword = \"TODO\"
position = \"last-child\"
body = \"Text.\\n- item\""
 :steps ((:command org-capture :arguments (nil "z") :input "Water SPC the SPC ferns RET" :target "Day")
         (:command org-schedule :arguments (nil "2024-02-29") :target "Water the ferns"))
 :profiles (org-defaults sample-preferences))
