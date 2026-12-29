;; F16. org-log-note-clock-out: the note goes below the line, as a list item without heading.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12" :note "Rainy."))
 :variables ((org-log-note-clock-out t))
 :profiles (org-defaults sample-preferences))
