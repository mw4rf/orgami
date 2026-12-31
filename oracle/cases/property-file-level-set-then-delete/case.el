;; F09. Before the first headline: a first property and its removal give the text back.
(:time "2024-02-29 14:05"
 :target nil
 :steps ((:command org-set-property :arguments ("A" "1"))
         (:command org-delete-property :arguments ("A")))
 :unchanged t
 :profiles (org-defaults sample-preferences))
