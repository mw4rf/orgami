;; F02. org-todo with prefix argument -1: every repeater of the entry becomes +0, in the title and
;; in properties too.
(:time "2024-02-29 14:05"
 :target "Walk <2024-02-28 Wed +1w>"
 :command org-todo
 :arguments (-1)
 :settings "log.done = \"time\""
 :profiles (org-defaults))
