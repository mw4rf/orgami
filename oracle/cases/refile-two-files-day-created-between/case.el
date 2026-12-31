;; F12. The day is created before a later one in the date tree of a third file, then an entry of each of two files goes there.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command orgami-oracle-datetree-find-today :file "target.org" :target nil)
         (:command orgami-oracle-refile :target "Walk"
          :arguments ("target.org" "2024" "2024-02 February" "2024-02-29 Thursday"))
         (:command orgami-oracle-refile :file "next.org" :target "Run"
          :arguments ("target.org" "2024" "2024-02 February" "2024-02-29 Thursday")))
 :profiles (org-defaults sample-preferences))
