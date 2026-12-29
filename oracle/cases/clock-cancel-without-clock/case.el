;; F16. Refused when no clock runs.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-clock-cancel :fails "No active clock"))
 :unchanged t
 :profiles (org-defaults sample-preferences))
