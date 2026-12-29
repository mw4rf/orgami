;; F12. org-log-refile = note: a cancelled note leaves no record; the entry is refiled.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command orgami-oracle-refile
 :arguments ("input.org" "Plan")
 :variables ((org-log-refile note))
 :note cancel
 :profiles (org-defaults sample-preferences))
