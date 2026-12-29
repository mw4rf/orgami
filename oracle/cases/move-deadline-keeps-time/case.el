;; F07. A deadline dragged to another day with org-deadline and its prompt: the time stays, and a
;; record is written.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-deadline
 :input "C-a C-k 2024-03-02 SPC 17:00 RET"
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
