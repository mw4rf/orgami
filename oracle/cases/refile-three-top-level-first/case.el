;; F12. Three entries to the first place of the top level; the last one goes first, so that they
;; keep their order.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command orgami-oracle-refile :target "Swim" :arguments ("input.org"))
         (:command orgami-oracle-refile :target "Run" :arguments ("input.org"))
         (:command orgami-oracle-refile :target "Walk" :arguments ("input.org")))
 :settings "refile.position = \"first-child\""
 :profiles (org-defaults sample-preferences))
