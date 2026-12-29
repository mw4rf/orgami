;; F07. Another end with org-schedule and its prompt: the day and the start are the same, and a
;; record is written.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :input "C-a C-k 2024-02-29 SPC 10:00-13:30 RET"
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
