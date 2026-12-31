;; F02. REPEAT_TO_STATE that is no keyword of the file wins over todo.repeat_to_state too: the
;; first state of the sequence.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("DONE")
 :settings "todo.repeat_to_state = \"NEXT\""
 :profiles (org-defaults sample-preferences))
