;; F16. The note below a line of the body.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12" :note "Rainy."))
 :settings "log.clock_into_drawer = false
log.clock_out_note = true"
 :profiles (org-defaults sample-preferences))
