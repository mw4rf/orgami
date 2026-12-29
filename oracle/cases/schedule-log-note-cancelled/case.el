;; F05. Date given: log = note, note cancelled: the date changes and nothing is recorded.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :arguments (nil "2024-03-05")
 :note cancel
 :settings "log.reschedule = \"note\"
log.redeadline = \"note\""
 :profiles (org-defaults sample-preferences))
