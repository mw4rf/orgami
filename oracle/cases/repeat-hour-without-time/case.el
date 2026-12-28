;; F02. +2h without time of day: Emacs stops half way: the entry is reset, LAST_REPEAT and the
;; record are written, and the date does not move.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("DONE")
 :fails "Cannot repeat in 2 hour(s) because no hour has been set"
 :profiles (org-defaults sample-preferences))
