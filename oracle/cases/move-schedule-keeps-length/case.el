;; F07. A drag to another day and time with org-schedule and its prompt: the range as long as
;; before, repeater kept, record written.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :input "C-a C-k 2024-03-02 SPC 14:15-16:15 RET"
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
