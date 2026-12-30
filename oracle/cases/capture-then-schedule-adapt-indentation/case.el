;; F11 then F05. A captured task is scheduled by the command: at the top level with format.adapt_indentation = true, which the command follows and the template does not.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.adapt_indentation = true
[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\" }
keyword = \"TODO\"
position = \"last-child\"
properties = { ID = \"11111111-1111-4111-8111-000000000001\" }"
 :steps ((:command org-capture :arguments (nil "z") :input "09:05 SPC Water SPC the SPC ferns RET" :target nil)
         (:command org-schedule :arguments (nil "2024-02-29") :target "09:05 Water the ferns" :file "target.org"))
 :profiles (org-defaults sample-preferences))
