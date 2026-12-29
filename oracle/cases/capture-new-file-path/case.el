;; F21. An outline in a file that does not exist: refused, no file is created.
(:time "2024-02-29 14:05"
 :target nil
 :settings "[[capture.template]]
 key = \"z\"
 name = \"Test\"
 target = { file = \"new.org\", outline = [\"Plan\"] }"
 :command org-capture
 :arguments (nil "z")
 :input ""
 :fails "Heading not found on level 1: Plan"
 :unchanged t
 :profiles (org-defaults sample-preferences))
