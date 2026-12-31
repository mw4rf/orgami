;; F11. Cookies in the title and boxes on two levels, checkboxes.hierarchical = true.
(:time "2024-02-29 14:05"
 :target nil
 :command org-capture
 :arguments (nil "z")
 :input "New SPC [/] RET"
 :settings "checkboxes.hierarchical = true
[[capture.template]]
key = \"z\"
name = \"Test\"
target = { file = \"target.org\", outline = [\"Plan\"] }
body = \"- [ ] a\\n  - [X] b\\n  - [X] c\""
 :profiles (org-defaults sample-preferences))
