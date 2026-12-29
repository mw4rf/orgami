;; F16. org-clock-rounding-minutes = 5: both ends are rounded.
(:time "2024-02-29 14:07"
 :target "Walk"
 :steps ((:command org-clock-in)
         (:command org-clock-out :time "2024-02-29 15:13"))
 :variables ((org-clock-rounding-minutes 5))
 :profiles (org-defaults sample-preferences))
