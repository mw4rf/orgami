;; F09. The heading of a day that org-datetree-find-date-create has just made: two properties, another value, a removal.
(:time "2024-02-29 14:05"
 :target nil
 :steps ((:command orgami-oracle-datetree-find-today)
         (:command org-set-property :arguments ("A" "1") :target "2024-02-29 Thursday")
         (:command org-set-property :arguments ("Effort" "1:00") :target "2024-02-29 Thursday")
         (:command org-set-property :arguments ("A" "22") :target "2024-02-29 Thursday")
         (:command org-delete-property :arguments ("Effort") :target "2024-02-29 Thursday"))
 :profiles (org-defaults sample-preferences))
