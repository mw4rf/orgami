;; M13-T12. A total in hours with two decimals.
(:time "2024-02-29 14:05"
 :target "Garden"
 :steps ((:command org-duration-set-regexps)
         (:command org-dblock-update :at "#+BEGIN|: columnview"))
 :settings "format.duration_display = \"decimal\""
 :profiles (org-defaults))
