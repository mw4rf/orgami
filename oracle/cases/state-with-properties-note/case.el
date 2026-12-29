;; F01. The change of state asks for a note.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-todo :arguments ("WAIT") :note "Rain is forecast."))
 :profiles (org-defaults sample-preferences))
