;; F05. Removal: items of the same kind in the body are removed too, even in a block, with their
;; line when nothing is left on it; in the middle of a line both spaces go and two words are
;; joined.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-schedule
 :arguments ((4))
 :settings "log.reschedule = \"none\"
log.redeadline = \"none\""
 :profiles (org-defaults sample-preferences))
