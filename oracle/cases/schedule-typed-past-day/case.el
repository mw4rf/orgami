;; F05. Prompt: a month and a day that are past, without org-read-date-prefer-future.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :input "2-10 RET"
 :settings "dates.prefer_future = false"
 :profiles (org-defaults))
