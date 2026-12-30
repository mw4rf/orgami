;; F10. ids.ensure = "touched" (DEC-028): a change of state, then an ID. The drawer goes above the
;; record of the state.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-todo :arguments ("HOLD"))
         (:command org-id-get-create))
 :ids ("11111111-1111-4111-8111-000000000001")
 :profiles (org-defaults sample-preferences))
