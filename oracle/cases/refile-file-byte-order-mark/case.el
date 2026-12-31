;; F12. First entry of the top level of a file that starts with a byte order mark and a
;; headline: org-refile inserts before the second headline, or at the end when there is none,
;; not before the first.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command orgami-oracle-refile
 :arguments ("target.org")
 :settings "refile.position = \"first-child\""
 :profiles (org-defaults sample-preferences))
