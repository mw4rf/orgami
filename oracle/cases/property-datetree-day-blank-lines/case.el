;; F09. The heading of a new day at the end of a file with blank lines between headings, then a property.
(:time "2024-02-29 14:05"
 :target nil
 :steps ((:command orgami-oracle-datetree-find-today)
         (:command org-set-property :arguments ("A" "1") :target "2024-02-29 Thursday"))
 :profiles (org-defaults sample-preferences))
