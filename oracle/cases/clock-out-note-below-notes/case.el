;; F16. log.states_order_reversed = false: the note goes below the line, at the end of the logbook.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12" :note "Rainy."))
 :settings "log.states_order_reversed = false
log.clock_out_note = true"
 :profiles (org-defaults sample-preferences))
