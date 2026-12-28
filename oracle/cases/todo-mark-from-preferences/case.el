;; F01. Marks given by the preferences (log_enter, log_leave) act as those of a #+TODO: line.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-todo
 :arguments ("WAIT")
 :note "Rain."
 :settings "[[todo.sequence]]
active = [\"TODO\", \"WAIT\"]
done = [\"DONE\"]
[todo.keyword.WAIT]
log_enter = \"note\"
log_leave = \"time\""
 :profiles (org-defaults sample-preferences))
