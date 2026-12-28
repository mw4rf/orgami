;; F07. org-timestamp on a timestamp of the body: a date typed over the proposal drops the range
;; and keeps the repeater.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "<2024-|02"
 :command org-timestamp
 :input "C-a C-k 2024-03-05 RET"
 :profiles (org-defaults sample-preferences))
