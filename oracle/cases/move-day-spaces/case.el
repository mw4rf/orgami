;; F07. Several spaces inside a timestamp are reduced, those before a cookie are not.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "<2024-|02"
 :command org-timestamp-up-day
 :profiles (org-defaults sample-preferences))
