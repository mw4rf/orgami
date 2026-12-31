;; F12. The day is created in a date tree, then an entry of each of two earlier days of the tree goes there.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command orgami-oracle-datetree-find-today :target nil)
         (:command orgami-oracle-refile :target "Walk"
          :arguments ("input.org" "2024" "2024-02 February" "2024-02-29 Thursday"))
         (:command orgami-oracle-refile :target "Run"
          :arguments ("input.org" "2024" "2024-02 February" "2024-02-29 Thursday")))
 :profiles (org-defaults sample-preferences))
