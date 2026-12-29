;; F07. More than 16 characters after the time: S-right does not find the timestamp.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "<2024-|02"
 :command org-timestamp-up-day
 :fails "Not at a timestamp"
 :unchanged t
 :profiles (org-defaults sample-preferences))
