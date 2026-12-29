;; F02. More than 16 characters after the time: Emacs resets the entry, then does not find the
;; timestamp.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("DONE")
 :fails "Not at a timestamp"
 :profiles (org-defaults sample-preferences))
