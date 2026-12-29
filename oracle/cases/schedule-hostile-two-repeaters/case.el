;; F05. Date given: two SCHEDULED items with cookies: the first is replaced and gets the cookies
;; of the last.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :arguments (nil "2024-03-05")
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
