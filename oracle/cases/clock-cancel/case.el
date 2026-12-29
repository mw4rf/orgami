;; F16. Cancelling removes the line, and the drawer it was alone in.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-cancel :time "2024-02-29 15:12"))
 :unchanged t
 :profiles (org-defaults sample-preferences))
