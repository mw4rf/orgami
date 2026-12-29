;; F12. The same for an entry that has children: Emacs pastes it before its first child, then
;; deletes the wrong text, and the child is there twice.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command orgami-oracle-refile
 :arguments ("input.org")
 :variables ((org-reverse-note-order t))
 :profiles (org-defaults sample-preferences))
