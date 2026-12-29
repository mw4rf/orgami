;; F19. org-insert-link: Backslashes before a bracket and at the end of the target are doubled, the others stay.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "See |"
 :command org-insert-link
 :arguments (nil "*a\\b \\[c\\] d\\" "x")
 :profiles (org-defaults sample-preferences))
