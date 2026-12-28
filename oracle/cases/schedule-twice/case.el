;; F05. Date given twice: the second record goes above the first.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-schedule :arguments (nil "2024-03-05"))
         (:command org-schedule :arguments (nil "2024-03-06") :time "2024-02-29 15:00"))
 :settings "log.reschedule = \"time\"
log.redeadline = \"time\""
 :profiles (org-defaults sample-preferences))
