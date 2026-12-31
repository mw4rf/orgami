;; F12. Three entries of the target file, before and after the target, first child; the last one
;; goes first, so that they keep their order.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command orgami-oracle-refile :target "Swim" :arguments ("input.org" "Plan"))
         (:command orgami-oracle-refile :target "Run" :arguments ("input.org" "Plan"))
         (:command orgami-oracle-refile :target "Walk" :arguments ("input.org" "Plan")))
 :settings "refile.position = \"first-child\""
 :profiles (org-defaults sample-preferences))
