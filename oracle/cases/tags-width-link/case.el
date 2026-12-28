;; F04. A link in the title: the alignment counts the description that is displayed, not the text
;; of the link.
(:time "2024-02-29 14:05"
 :target "[[https://example.org/a/long/path][dog]]"
 :command org-set-tags-command
 :input "a RET"
 :settings "tags.column = -30"
 :profiles (org-defaults))
