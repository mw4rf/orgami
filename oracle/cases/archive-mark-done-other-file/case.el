;; F14. archive.mark_done = true: an entry that is done stays as it is.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-archive-subtree
 :settings "archive.mark_done = true
[[todo.sequence]]
active = [\"TODO\"]
done = [\"DONE\", \"DROP\"]"
 :profiles (org-defaults sample-preferences))
