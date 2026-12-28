;; F03. A letter outside the range is refused.
(:time "2024-02-29 14:05"
 :target "Walk"
 :command org-priority
 :arguments (68)
 :fails "Invalid action: `68'.  Action must be one of `up', `down', `set', `remove' or a value between `A' and `C'"
 :unchanged t
 :profiles (org-defaults sample-preferences))
