;; F01. As todo-marks-twice with states_order_reversed = false.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("HOLD"))
         (:command org-todo :arguments ("DONE") :time "2024-02-29 15:00"))
 :settings "log.states_order_reversed = false"
 :profiles (org-defaults sample-preferences))
