;; F14. archive.newest_first = true: two entries, to a new archive file.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-archive-subtree)
         (:command org-archive-subtree :target "Run"))
 :settings "archive.newest_first = true"
 :profiles (org-defaults sample-preferences))
