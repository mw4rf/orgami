;; F07. A drag to another day, start and duration, with org-schedule and its prompt: new range,
;; repeater kept, record written.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :input "C-a C-k 2024-03-05 SPC 9:00-9:45 RET"
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
