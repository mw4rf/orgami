;; F09. The date tree of a file without text, then a property of the day.
(:time "2024-02-29 14:05"
 :target nil
 :steps ((:command orgami-oracle-datetree-find-today)
         (:command org-set-property :arguments ("A" "1") :target "2024-02-29 Thursday"))
 :profiles (org-defaults sample-preferences))
