;; F09. Before the first headline: a first property, a second, then another value for the first.
(:time "2024-02-29 14:05"
 :target nil
 :steps ((:command org-set-property :arguments ("A" "1"))
         (:command org-set-property :arguments ("Effort" "1:00"))
         (:command org-set-property :arguments ("A" "22")))
 :profiles (org-defaults sample-preferences))
