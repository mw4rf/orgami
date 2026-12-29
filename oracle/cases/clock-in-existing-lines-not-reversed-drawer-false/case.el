;; F16. log.states_order_reversed = false: the line goes between the first clock line and the
;; second, not after the last.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-clock-in
 :settings "log.clock_into_drawer = false\nlog.states_order_reversed = false"
 :profiles (org-defaults sample-preferences))
