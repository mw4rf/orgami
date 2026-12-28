;; F07. A timestamp without day name gets one.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "<2024-|02"
 :command org-timestamp-up-day
 :profiles (org-defaults sample-preferences))
