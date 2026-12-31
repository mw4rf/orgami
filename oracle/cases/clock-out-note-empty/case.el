;; F16. An empty note writes nothing.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12" :note ""))
 :settings "log.clock_out_note = true"
 :profiles (org-defaults sample-preferences))
