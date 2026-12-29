;; F11. Keyword, tags, deadline, schedule, properties and text: DEADLINE stands before
;; SCHEDULED, property values are aligned.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }
 keyword = \"TODO\"
 tags = [\"a\", \"b\"]
 scheduled = \"today\"
 deadline = \"ask\"
 properties = { Effort = \"0:30\", KEY = \"v\" }
 body = \"Line one.\\n  Line two.\""
 :command org-capture
 :arguments (nil "z")
 :input "New SPC entry RET 2024-03-04 SPC 10:00-11:30 RET"
 :profiles (org-defaults sample-preferences))
