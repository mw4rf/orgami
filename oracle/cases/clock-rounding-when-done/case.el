;; F16. clock.rounding_minutes = 5: entering a done state rounds the end too.
(:time "2024-02-29 14:07"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:13"))
 :settings "clock.rounding_minutes = 5"
 :profiles (org-defaults sample-preferences))
