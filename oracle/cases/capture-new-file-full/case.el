;; F21. The same with keyword, schedule and text.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"new.org\" }
 keyword = \"TODO\"
 scheduled = \"today\"
 body = \"Text.\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
