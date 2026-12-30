;; F10. ids.ensure = "touched" (DEC-028): a date, then an ID. The drawer goes under the new line.
(:time "2024-02-29 14:05"
 :target "Walk"
 :steps ((:command org-schedule :arguments (nil "2024-03-05"))
         (:command org-id-get-create))
 :ids ("11111111-1111-4111-8111-000000000001")
 :profiles (org-defaults sample-preferences))
