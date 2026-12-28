;; F01. Two commands: done, then TODO again. The spaces after the keyword and before the tags do
;; not come back.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("DONE"))
         (:command org-todo :arguments ("TODO") :time "2024-02-29 15:00"))
 :settings "log.done = \"time\""
 :profiles (org-defaults sample-preferences))
