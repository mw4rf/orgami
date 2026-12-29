;; F07. org-timestamp on a timestamp of the body: a range that now passes midnight, typed as
;; 23:30+1, gives 24:30.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "<2024-|02"
 :command org-timestamp
 :input "C-a C-k 2024-02-29 SPC 23:30+1 RET"
 :profiles (org-defaults sample-preferences))
