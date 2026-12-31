;; F12. The file starts with a headline: org-refile inserts before the second headline of the
;; file, here the entry itself.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command orgami-oracle-refile
 :arguments ("input.org")
 :settings "refile.position = \"first-child\""
 :profiles (org-defaults sample-preferences))
