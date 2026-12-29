;; M8-T09. The line that ends the drawer around the list, below a line like the start of another drawer.
;; Emacs takes the line for a blank one below the list and deletes it with what is around, then ends
;; with an error, "Wrong type argument: number-or-marker-p, nil". The error is caught, and the mark says so.
(:time "2024-02-29 14:05"
 :target "Walk"
 :at "  :E|ND:
"
 :command eval-expression
 :arguments
 ((condition-case nil
      (call-interactively (quote org-meta-return))
    (error (insert "<!>"))))
 :profiles (org-defaults sample-preferences))
