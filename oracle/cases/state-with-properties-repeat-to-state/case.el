;; F01. A property set before says which state follows the completion.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-set-property :arguments ("REPEAT_TO_STATE" "NEXT"))
         (:command org-todo :arguments ("DONE")))
 :profiles (org-defaults sample-preferences))
