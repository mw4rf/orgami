;; F12. Three entries to another file, last child.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command orgami-oracle-refile :target "Walk" :arguments ("target.org" "Plan"))
         (:command orgami-oracle-refile :target "Run" :arguments ("target.org" "Plan"))
         (:command orgami-oracle-refile :target "Swim" :arguments ("target.org" "Plan")))
 :profiles (org-defaults sample-preferences))
