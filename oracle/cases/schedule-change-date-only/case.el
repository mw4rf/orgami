;; F05. Date given: the old time of day goes when the new date has none; so does a range.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :arguments (nil "2024-03-05")
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
