;; F11. blank_before_new_entry = never, last child: existing blank lines stay.
(:time "2024-02-29 14:05"
 :target nil
 :settings "format.blank_before_new_entry = \"never\"
 [[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"target.org\", outline = [\"Plan\"] }
 position = \"last-child\""
 :command org-capture
 :arguments (nil "z")
 :input "New RET"
 :profiles (org-defaults sample-preferences))
