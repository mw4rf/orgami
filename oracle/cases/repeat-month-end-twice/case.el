;; F02. 31 January + 1 month, done twice: the second step starts from 2 March. LAST_REPEAT is
;; replaced.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("DONE") :time "2024-01-31 14:05")
         (:command org-todo :arguments ("DONE") :time "2024-03-02 09:00"))
 :profiles (org-defaults sample-preferences))
