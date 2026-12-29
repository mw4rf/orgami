;; F16. A note after a clock: in the same logbook when log.into_drawer names it; under Org's
;; defaults above the drawer.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12")
         (:command org-add-note :time "2024-02-29 15:20" :note "Fine."))
 :profiles (org-defaults sample-preferences))
