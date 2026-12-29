;; F07. More than 16 characters after the time: S-up does not find it either.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "1|0:00-"
 :command org-timestamp-up
 :fails "Not at a timestamp"
 :unchanged t
 :profiles (org-defaults sample-preferences))
