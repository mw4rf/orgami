;; F01. Two recorded changes: the second record goes above the first in the drawer, and in the
;; body.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("HOLD"))
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:00"))
 :profiles (org-defaults sample-preferences))
