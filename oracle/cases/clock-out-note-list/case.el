;; F16. A note with an empty line, a list and blanks at both ends.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12" :note "  Rainy.\n\n- one\n  - two\n\n"))
 :variables ((org-log-note-clock-out t))
 :profiles (org-defaults sample-preferences))
