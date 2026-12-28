;;; orgami-oracle-tests.el --- Tests of the harness itself  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; Run by every ./og oracle, before the cases.

;;; Code:

(require 'ert)
(require 'orgami-oracle)

(defun orgami-oracle-tests--get (text path)
  "Return the value at PATH in the TOML document TEXT."
  (orgami-oracle-toml-get (orgami-oracle-toml-parse text) path))

(ert-deftest orgami-oracle-toml-values ()
  (pcase-dolist (`(,text ,value)
                 '(("a = \"x # \\\"y\\\" \\u00e9\" # comment" "x # \"y\" é")
                   ("a = 'C:\\n'" "C:\\n")
                   ("a = -77" -77)
                   ("a = 1.5" 1.5)
                   ("a = true" t)
                   ("a = false" :false)
                   ("a = []" [])
                   ("a = [\n  \"x\", # one\n  \"y\",\n]\n" ["x" "y"])))
    (should (equal (orgami-oracle-tests--get text "a") value))))

(ert-deftest orgami-oracle-toml-tables ()
  (let ((table (orgami-oracle-toml-parse
                (concat "[a.\"é b\"]\r\nk = 1\r\n[[l]]\nn = 1\n[[l]]\nn = 2\n[l.sub]\nz = 3\n"
                        "[t]\ni = [{ x = 1, y.z = 2 }]\n"))))
    (should (equal (orgami-oracle-toml-get table "a.é b.k") 1))
    (let ((last (aref (gethash "l" table) 1)))
      (should (equal (gethash "n" last) 2))
      (should (equal (orgami-oracle-toml-get last "sub.z") 3)))
    (should (equal (orgami-oracle-toml-get (aref (orgami-oracle-toml-get table "t.i") 0) "y.z")
                   2))))

(ert-deftest orgami-oracle-toml-refuses-what-it-cannot-read ()
  (dolist (text '("a" "a =" "a = 1 2" "a = 1\na = 2" "a = \"\"\"x\"\"\"" "a = 2024-01-01"
                  "a = 0x10" "a = \"x" "a = [1 2]" "[a" "[a]\n[a]" "a = 1\n[a]" "a = True"))
    (should-error (orgami-oracle-toml-parse text))))

(ert-deftest orgami-oracle-settings-of-sample-preferences ()
  (let ((settings (orgami-oracle-translate
                   (orgami-oracle-toml-parse
                    (orgami-oracle--read-file "profiles/sample-preferences.toml")))))
    (pcase-dolist
        (`(,variable . ,value)
         '((org-todo-keywords
            . ((sequence "TODO(t)" "IMPERATIF(i)" "EVENT(e)" "ONGOING" "AWAITING(w)" "NEXT"
                         "PAUSED" "|" "DONE(d)" "CANCELLED(c)" "SOMEDAY" "FACTURER(f)")))
           (org-tags-column . 0)
           (org-log-done . time)
           (org-log-into-drawer . "LOGBOOK")
           (org-log-reschedule . time)
           (org-adapt-indentation . nil)
           (org-blank-before-new-entry . ((heading . nil) (plain-list-item . nil)))
           (org-id-link-to-org-use-id . t)))
      (should (equal (assq variable settings) (cons variable value))))))

(ert-deftest orgami-oracle-documented-defaults-are-the-defaults-of-org ()
  "The default values of plan/CONFIG.md, translated, are those of Org.
`log.clock_into_drawer' is left out: its documented default \"LOGBOOK\" is not Org's t."
  (let ((settings
         (orgami-oracle-translate
          (orgami-oracle-toml-parse
           "[[todo.sequence]]
type = \"sequence\"
active = [\"TODO\"]
done = [\"DONE\"]
[tags]
inherit = true
exclude_from_inheritance = []
column = -77
[priorities]
highest = \"A\"
lowest = \"C\"
default = \"B\"
[log]
done = \"none\"
into_drawer = \"\"
reschedule = \"none\"
redeadline = \"none\"
repeat = \"time\"
states_order_reversed = true
[format]
property_format = \"%-10s %s\"
blank_before_new_entry = \"auto\"
adapt_indentation = false
list_indent_offset = 0
[ids]
link_with_id = false
[archive]
location = \"%s_archive::\"
"))))
    (should (= (length settings)
               (1- (seq-count #'cadr orgami-oracle-settings))))
    (pcase-dolist (`(,variable . ,value) settings)
      (let ((default (eval (car (get variable 'standard-value)) t)))
        ;; "|" may be omitted when the last keyword is the only done state.
        (should (equal (cons variable (if (eq variable 'org-todo-keywords)
                                          '((sequence "TODO" "|" "DONE"))
                                        default))
                       (cons variable value)))))))

(ert-deftest orgami-oracle-settings-of-keywords ()
  (should (equal (orgami-oracle-translate
                  (orgami-oracle-toml-parse
                   "[todo.keyword.TODO]\nkey = \"t\"\nlog_enter = \"note\"\nlog_leave = \"time\"
[todo.keyword.DONE]\nlog_enter = \"time\""))
                 '((org-todo-keywords (sequence "TODO(t@/!)" "|" "DONE(!)"))))))

(ert-deftest orgami-oracle-settings-refuses-unknown-values ()
  (dolist (text '("log.done = \"maybe\"" "log.done = true" "tags.column = \"0\""
                  "tags.inherit = \"yes\"" "priorities.highest = \"a\""))
    (should-error (orgami-oracle-translate (orgami-oracle-toml-parse text))))
  (should-error (orgami-oracle-check-translated (orgami-oracle-toml-parse "log.doen = \"time\""))))

(ert-deftest orgami-oracle-clock-refuses-impossible-time ()
  (dolist (time '("2023-02-29 10:00" "2024-02-29" "2024-02-29 25:00" "today"))
    (should-error (orgami-oracle-freeze time))))

(defun orgami-oracle-tests--dump (text)
  "Return the headlines of the dump of TEXT, without the header."
  (with-temp-buffer
    (org-mode)
    (insert text)
    (let ((dump (orgami-oracle-syntax-dump "x.org" 'org-defaults nil)))
      (substring dump (or (string-match "\n\nheadline" dump) (length dump))))))

(ert-deftest orgami-oracle-syntax-dump-of-every-field ()
  (should (equal (orgami-oracle-tests--dump
                  (concat "Text\n** TODO [#A] COMMENT A \\ b\tc :x:y:\n"
                          "SCHEDULED: <2024-02-29 Thu> CLOSED: [2024-02-28 Wed]\n"
                          ":PROPERTIES:\n:Key: secret\n:END:\nText\n* \n"))
                 (concat "\n\nheadline: 2\nline: 2\nkeyword: TODO\npriority: A\ncomment: yes\n"
                         "title: A \\\\ b\\u0009c\ntags: :x:y:\nCLOSED: [2024-02-28 Wed]\n"
                         "SCHEDULED: <2024-02-29 Thu>\nproperties: Key\n"
                         "components-title: COMMENT A \\\\ b\\u0009c\n"
                         "\nheadline: 1\nline: 8\ntitle:\n"))))

(ert-deftest orgami-oracle-syntax-dump-without-headline ()
  (should (equal (orgami-oracle-tests--dump "Text\n") "")))

(ert-deftest orgami-oracle-syntax-lower-case-depends-on-the-caller ()
  "The parser accepts lower case in two places when `case-fold-search' is t, its default.
It then takes any planning keyword in lower case for CLOSED.  Dumps are made with nil."
  (let ((text "* [#a] Title\ndeadline: <2024-02-29 Thu>\n")
        (read (lambda (fold)
                (let* ((case-fold-search fold)
                       (headline (org-element-map (org-element-parse-buffer 'element)
                                     'headline #'identity nil t)))
                  (list (org-element-property :priority headline)
                        (org-element-property :raw-value headline)
                        (org-element-property :deadline headline)
                        (org-element-property
                         :raw-value (org-element-property :closed headline)))))))
    (with-temp-buffer
      (org-mode)
      (insert text)
      (should (equal (funcall read t) '(?a "Title" nil "<2024-02-29 Thu>")))
      (should (equal (funcall read nil) '(nil "[#a] Title" nil nil))))
    (should (equal (orgami-oracle-tests--dump text)
                   "\n\nheadline: 1\nline: 1\ntitle: [#a] Title\n"))))

(ert-deftest orgami-oracle-syntax-characters-of-tags ()
  "A tag character is a letter, a mark, a letter number, a decimal digit, or one of _ @ # %.
Compared for every character, by its Unicode general category; plan/ORG-FORMAT.md relies on it."
  (let (wrong)
    (dotimes (character #x110000)
      (unless (<= #xd800 character #xdfff)
        (unless (eq (and (string-match-p org-tag-re (string character)) t)
                    (and (or (memq character '(?_ ?@ ?# ?%))
                             (memq (get-char-code-property character 'general-category)
                                   '(Lu Ll Lt Lm Lo Mn Mc Me Nl Nd)))
                         t))
          (push character wrong))))
    (should-not (mapcar (lambda (character) (format "U+%04X" character)) (nreverse wrong)))))

;; Calls of commands

(defmacro orgami-oracle-tests--in-org (text &rest body)
  "Run BODY at the start of a displayed Org buffer that holds TEXT."
  (declare (indent 1))
  `(with-temp-buffer
     (switch-to-buffer (current-buffer))
     (org-mode)
     (insert ,text)
     (goto-char (point-min))
     ,@body))

(ert-deftest orgami-oracle-case-refuses-wrong-keys ()
  (let ((keys orgami-oracle--step-keys))
    (orgami-oracle--check-keys "x" '(:command org-todo :note cancel :prefix (4)) keys)
    (dolist (step '((:command org-todo :nott "x") (:command org-no-such-command) (:note "x")
                    (:command org-todo :note later) (:command org-todo :prefix "4")))
      (should-error (orgami-oracle--check-keys "x" step keys)))))

(ert-deftest orgami-oracle-target-and-cursor ()
  (orgami-oracle-tests--in-org "Text\n* TODO [#A] Walk :a:\none two\n** Run\nthree two\n* Swim\n* Swim\n"
    (orgami-oracle--go-to-target "Walk")
    (should (looking-at-p "\\* TODO"))
    (orgami-oracle--go-to-target "Walk" "one t|wo")
    (should (looking-at-p "wo\n"))
    (orgami-oracle--go-to-target nil)
    (should (bobp))
    (dolist (wrong '(("Swim") ("Fly") ("Walk" "one two") ("Walk" "th|ree") ("Walk" "o|")))
      (should-error (apply #'orgami-oracle--go-to-target wrong)))))

(ert-deftest orgami-oracle-input-must-match-the-prompts ()
  (orgami-oracle-tests--in-org "* Walk\n"
    (orgami-oracle--call 'org-set-tags-command nil :interactive t :input "a RET")
    (should (string-suffix-p ":a:\n" (buffer-string)))
    (should-error (orgami-oracle--call 'org-set-tags-command nil :interactive t :input "b"))
    (should-error (orgami-oracle--call 'org-set-tags-command nil :interactive t :input "b RET c"))))

(ert-deftest orgami-oracle-returns-the-message-of-a-refusal ()
  (orgami-oracle-tests--in-org "* Walk\n"
    (should (equal (orgami-oracle--call 'org-set-property '("My key" "x"))
                   "Invalid property name: \"My key\""))
    (should-not (orgami-oracle--call 'org-set-property '("Key" "x")))))

(ert-deftest orgami-oracle-notes ()
  (orgami-oracle-tests--in-org "* Walk\n"
    (orgami-oracle--call 'org-add-note nil :note 'cancel)
    (should (equal (buffer-string) "* Walk\n"))
    (orgami-oracle--call 'org-add-note nil :note "One\nTwo")
    (should (string-suffix-p " \\\\\n  One\n  Two" (buffer-string)))
    (should-error (orgami-oracle--call 'org-todo '("TODO") :note "x")))
  (orgami-oracle-tests--in-org "* Walk\n"
    (should-error (orgami-oracle--call 'org-add-note nil)))
  (when (get-buffer "*Org Note*") (kill-buffer "*Org Note*")))

;; Frozen last: the clock of this process does not start again.
(ert-deftest orgami-oracle-zz-log-record-at-frozen-time ()
  "A record written from `post-command-hook' is stored and carries the frozen time."
  (orgami-oracle-freeze "2001-09-09 01:46:40")
  (let ((org-log-reschedule 'time)
        (org-log-into-drawer "LOGBOOK"))
    (with-temp-buffer
      (switch-to-buffer (current-buffer))
      (org-mode)
      (insert "* TODO Walk\nSCHEDULED: <2001-01-01 Mon>\n")
      (goto-char (point-min))
      (orgami-oracle--call 'org-schedule '(nil "2001-10-01"))
      (should (equal (buffer-substring-no-properties (point-min) (point-max))
                     (concat "* TODO Walk\nSCHEDULED: <2001-10-01 Mon>\n:LOGBOOK:\n"
                             "- Rescheduled from \"[2001-01-01 Mon]\" on [2001-09-09 Sun 01:46]\n"
                             ":END:\n"))))))

(provide 'orgami-oracle-tests)
;;; orgami-oracle-tests.el ends here
