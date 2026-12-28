;; F01. A state that the file does not know is refused and nothing is written.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("DONE")
 :fails "State `DONE' not valid in this file"
 :unchanged t
 :profiles (org-defaults sample-preferences))
