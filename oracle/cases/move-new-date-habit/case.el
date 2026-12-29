;; F07. org-timestamp on a timestamp with .+2d/4d -1d: a typed date loses the end of the
;; cookies.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "<2024-|02"
 :command org-timestamp
 :input "C-a C-k 2024-03-05 RET"
 :profiles (org-defaults sample-preferences))
