;; F05. Removal: two SCHEDULED items on the line: both go, and the record gives the date of the
;; last.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :arguments ((4))
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
