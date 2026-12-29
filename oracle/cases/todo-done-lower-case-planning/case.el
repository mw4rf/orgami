;; F01. org-todo compares case: it does not see scheduled: as a planning line and puts CLOSED on
;; a line of its own above, which makes the old line body text.
(:time "2024-02-29 14:05"
 :target "Walk"
 :settings "log.done = \"time\""
 :command org-todo
 :arguments ("DONE")
 :profiles (org-defaults sample-preferences))
