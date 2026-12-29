;; F16. The same with blanks at the end of the line, for which Emacs asks nothing: they go away.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:12"))
 :variables ((org-clock-in-resume t))
 :profiles (org-defaults sample-preferences))
