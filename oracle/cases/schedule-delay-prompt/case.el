;; F05. Two prefix arguments: the cookie is written behind a repeater of the form .+2d/4d, in
;; place and without a record.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :arguments ((16))
 :input "C-a C-k 2024-03-11 RET"
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
