;; F02. A repeater after scheduled: only works when log.done writes CLOSED above it, as under
;; the sample preferences; under Org's defaults the entry stays done and the date does not move.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("DONE")
 :profiles (org-defaults sample-preferences))
