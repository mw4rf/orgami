;; F12. org-log-refile = time: a record Refiled on, in the logbook drawer or after the property
;; drawer.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command orgami-oracle-refile
 :arguments ("input.org" "Plan")
 :variables ((org-log-refile time))
 :profiles (org-defaults sample-preferences))
