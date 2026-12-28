;; F03. Removing a cookie that is not there is an error and writes nothing.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-priority
 :arguments (remove)
 :fails "No priority cookie found in line"
 :unchanged t
 :profiles (org-defaults sample-preferences))
