;; F12. An entry of each of two files, one after the other, under the first heading of a third one.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command orgami-oracle-refile :target "Walk"
          :arguments ("target.org" "Day"))
         (:command orgami-oracle-refile :file "next.org" :target "Run"
          :arguments ("target.org" "Day")))
 :profiles (org-defaults sample-preferences))
