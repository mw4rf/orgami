;; F05. Date given: the date it already has, but with a time that goes: a record.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :arguments (nil "2024-03-01")
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
