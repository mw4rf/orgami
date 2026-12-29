;; F12. The file starts with a headline that has children: the entry is inserted between that
;; headline and its children, which become children of the entry.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command orgami-oracle-refile
 :arguments ("input.org")
 :variables ((org-reverse-note-order t))
 :profiles (org-defaults sample-preferences))
