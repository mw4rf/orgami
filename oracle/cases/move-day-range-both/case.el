;; F07. Both timestamps of a date range, one after the other: the whole range moves.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-timestamp-up-day :at "<2024-|02" :prefix 2)
         (:command org-timestamp-up-day :at "<2024-|03-02" :prefix 2))
 :profiles (org-defaults sample-preferences))
