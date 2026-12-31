;; F16. clock.remove_zero = true: a drawer whose clocks went elsewhere stays, empty.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-set-property :arguments ("CLOCK_INTO_DRAWER" "TIMES"))
         (:command org-clock-out))
 :settings "clock.remove_zero = true"
 :profiles (org-defaults sample-preferences))
