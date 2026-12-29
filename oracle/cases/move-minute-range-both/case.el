;; F07. The times of both timestamps of a date range, one after the other: the whole range moves,
;; and each date follows its own time.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-timestamp-up :at "Thu 22:0|0" :prefix 135)
         (:command org-timestamp-up :at "Fri 06:3|0" :prefix 135))
 :profiles (org-defaults sample-preferences))
