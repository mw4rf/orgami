;; M13-T12. How long the units of a duration are, and a total in hours.
(:time "2024-02-29 14:05"
 :target "Garden"
 :steps ((:command org-duration-set-regexps)
         (:command org-dblock-update :at "#+BEGIN|: columnview"))
 :settings "format.duration_display = \"h:mm\""
 :profiles (org-defaults))
