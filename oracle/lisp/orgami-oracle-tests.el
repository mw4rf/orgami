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
  "The default values of plan/CONFIG.md, translated, are those of Org."
  (let ((settings
         (orgami-oracle-translate
          (orgami-oracle-toml-parse
           "[todo]
enforce_dependencies = false
enforce_checkbox_dependencies = false
repeat_to_state = \"\"
[[todo.sequence]]
type = \"sequence\"
active = [\"TODO\"]
done = [\"DONE\"]
[tags]
group_search = true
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
clock_into_drawer = true
refile = \"none\"
clock_out_note = false
done_with_time = true
keep_closed = false
[clock]
remove_zero = false
rounding_minutes = 0
out_when_done = true
in_state = \"\"
out_state = \"\"
[ical]
alarm_minutes = 0
[checkboxes]
hierarchical = true
[format]
property_format = \"%-10s %s\"
blank_before_new_entry = \"auto\"
adapt_indentation = false
list_indent_offset = 0
duration_display = \"h:mm\"
[durations]
hours_per_day = 24
days_per_week = 7
[ids]
link_with_id = false
[dates]
prefer_future = true
[refile]
position = \"last-child\"
[archive]
location = \"%s_archive::\"
context = [\"time\", \"file\", \"olpath\", \"category\", \"todo\", \"itags\"]
mark_done = false
inherited_tags = \"same-file\"
newest_first = false
file_header = true
"))))
    ;; `org-link-file-path-type' is `adaptive', which orgami does not have: OrgDefaultsTest says why.
    (should (= (1+ (length settings)) (seq-count #'cadr orgami-oracle-settings)))
    (should-not (assq 'org-link-file-path-type settings))
    (pcase-dolist (`(,variable . ,value) settings)
      (let ((default (eval (car (get variable 'standard-value)) t)))
        ;; "|" may be omitted when the last keyword is the only done state.  And orgami shows
        ;; hours, where Org turns them into days.
        (should (equal (cons variable (pcase variable
                                        ('org-todo-keywords '((sequence "TODO" "|" "DONE")))
                                        ('org-duration-format 'h:mm)
                                        (_ default)))
                       (cons variable value)))))))

(ert-deftest orgami-oracle-settings-of-keywords ()
  (should (equal (orgami-oracle-translate
                  (orgami-oracle-toml-parse
                   "[todo.keyword.TODO]\nkey = \"t\"\nlog_enter = \"note\"\nlog_leave = \"time\"
[todo.keyword.DONE]\nlog_enter = \"time\""))
                 '((org-todo-keywords (sequence "TODO(t@/!)" "|" "DONE(!)"))))))

(ert-deftest orgami-oracle-settings-refuses-unknown-values ()
  (dolist (text '("archive.context = [\"place\"]" "refile.position = \"first\""
                  "log.done = \"maybe\"" "log.done = true" "tags.column = \"0\""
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

(ert-deftest orgami-oracle-objects-of-titles-and-paragraphs ()
  "Places count characters from 1 and leave out the blanks after an object."
  (with-temp-buffer
    (org-mode)
    (insert "* 😀 *a /b/*  \n[[file+sys:a\n  b::c][d]] \\alpha <<e>>\n#+begin_verse\n=f=\n#+end_verse\n")
    (let ((dump (orgami-oracle-syntax-dump "x.org" 'org-defaults t)))
      (should (string-suffix-p
               (concat "title: 😀 *a /b/*\n"
                       "object: bold 1:5-1:11\n"
                       "object: italic 1:8-1:10\n"
                       "element: paragraph 2-3\n"
                       "object: link 2:1-3:11 bracket file+sys a b::c\n"
                       "object: entity 3:13-3:18\n"
                       "object: target 3:20-3:24\n"
                       "element: verse-block 4-6\n"
                       "object: verbatim 5:1-5:3\n")
               dump)))))

;; Letter case (oracle/README.md, "Letter case"; plan/ORG-FORMAT.md V-07)

(defconst orgami-oracle-tests--lower-case
  "#+title: keyword line
:properties:
:key: value
:end:
* todo Keyword
* TODO comment Word
* [#a] Priority
* Tag :archive:
* Planning
deadline: <2024-02-29 Thu>
* Property drawer
:properties:
:key: value
:end:
* Drawer
:name:
Text.
:end:
* Clock
clock: [2024-02-29 Thu 14:05]
* Blocks
#+begin_src
#+END_SRC
#+Begin_Quote
#+end_quote
* Table
| a |
#+tblfm: @1$1=1
* Footnote
[FN:a] Text.
"
  "Every word that Org knows, in a letter case other than its own.")

(defun orgami-oracle-tests--dump-under (fold)
  "Return the lines of the dump of the lower-case text under the value FOLD of `case-fold-search'."
  (with-temp-buffer
    (org-mode)
    (insert orgami-oracle-tests--lower-case)
    (let ((case-fold-search fold))
      (split-string (orgami-oracle-syntax-dump "x.org" 'org-defaults t) "\n"))))

(ert-deftest orgami-oracle-letter-case-of-the-parser ()
  "What Org's parser recognises in lower case, and which of it depends on its caller.
Two things do: the priority and the planning items of a headline.  For the rest the parser binds
`case-fold-search' itself, to nil for the TODO keyword and `COMMENT', to t for the elements."
  (with-temp-buffer (org-mode) (should (eq case-fold-search t)))
  (let ((folded (orgami-oracle-tests--dump-under t))
        (strict (orgami-oracle-tests--dump-under nil)))
    (should (equal (seq-difference folded strict)
                   '("priority: a" "title: Priority" "components-priority:"
                     "components-title: [#a] Priority" "CLOSED: <2024-02-29 Thu>")))
    (should (equal (seq-difference strict folded) '("title: [#a] Priority")))
    ;; Under both values.  No keyword, no COMMENT; the tag is not `org-element-archive-tag'.
    (dolist (line '("title: todo Keyword" "title: comment Word" "tags: :archive:" "properties: key"
                    "element: keyword 1-1" "element: planning 10-10" "element: property-drawer 12-14"
                    "element: drawer 16-18" "element: clock 20-20" "element: src-block 22-23"
                    "element: quote-block 24-25" "element: table 27-28"
                    "element: footnote-definition 30-30"))
      (should (member line folded))
      (should (member line strict)))
    (should-not (seq-some (lambda (line) (string-match-p "\\`\\(?:keyword\\|comment\\):" line))
                          (remove "keyword: TODO" folded))))
  (orgami-oracle-tests--in-org "* Tag :archive:\n* Tag :ARCHIVE:\n"
    (should-not (org-in-archived-heading-p))
    (forward-line)
    (should (org-in-archived-heading-p))))

(ert-deftest orgami-oracle-letter-case-of-other-characters ()
  "Folding never makes a character beyond ASCII equal to an ASCII letter.
The long s and the Kelvin sign, which Java folds to s and k, are not letters of a word of Org."
  (let ((case-fold-search t) found)
    (cl-loop for character from 128 below #x110000
             unless (<= #xd800 character #xdfff)
             when (string-match-p "[A-Z]" (string character))
             do (push character found))
    (should-not found)
    (should (string-match-p "[A-Z]" "a"))))

(defun orgami-oracle-tests--planning (word)
  "Return what each reader of Org finds in a planning line that holds WORD.
The list is: the item of the headline for the parser, the item of the planning element, and the names
under which `org-entry-get' finds it."
  (with-temp-buffer
    (org-mode)
    (insert "* A\n" word ": <2024-02-29 Thu>\n")
    (goto-char (point-min))
    (let* ((tree (org-element-parse-buffer 'element))
           (items (lambda (type)
                    (org-element-map tree type
                      (lambda (node)
                        (seq-filter (lambda (item) (org-element-property item node))
                                    '(:closed :deadline :scheduled)))
                      nil t))))
      (list (funcall items 'headline)
            (funcall items 'planning)
            (seq-filter (lambda (name) (org-entry-get nil name))
                        '("CLOSED" "DEADLINE" "SCHEDULED"))))))

(ert-deftest orgami-oracle-letter-case-of-planning-words ()
  "The readers of Org disagree on a planning word that is not in capitals.
Its parser takes it for CLOSED, whatever the word: `org-element--get-time-properties' finds the word
under the folding of the caller, then compares it with `equal'.  The planning element holds nothing.
Properties, and with them the commands, take it for what it says."
  (pcase-dolist
      (`(,word . ,expected)
       '(("CLOSED" (:closed) (:closed) ("CLOSED"))
         ("DEADLINE" (:deadline) (:deadline) ("DEADLINE"))
         ("SCHEDULED" (:scheduled) (:scheduled) ("SCHEDULED"))
         ("closed" (:closed) nil ("CLOSED"))
         ("deadline" (:closed) nil ("DEADLINE"))
         ("scheduled" (:closed) nil ("SCHEDULED"))
         ("Deadline" (:closed) nil ("DEADLINE"))))
    (should (equal (orgami-oracle-tests--planning word) expected)))
  (orgami-oracle-tests--in-org "* A\ndeadline: <2024-02-29 Thu>\n"
    (should (equal (format-time-string "%F" (org-get-deadline-time (point))) "2024-02-29"))
    (should-not (org-get-scheduled-time (point)))
    ;; The command replaces the item it reads.
    (orgami-oracle--call 'org-deadline '(nil "2024-03-01"))
    (should (equal (buffer-string) "* A\nDEADLINE: <2024-03-01 Fri>\n"))))

(ert-deftest orgami-oracle-letter-case-of-planning-words-in-the-agenda ()
  "The agenda sees the items in capitals, of a line whose first word is in capitals."
  (pcase-dolist
      (`(,line . ,expected)
       '(("DEADLINE: <2024-02-29 Thu>" "2024-02-29")
         ("deadline: <2024-02-29 Thu>")
         ("DEADLINE: <2024-02-29 Thu> deadline: <2024-03-01 Fri>" "2024-02-29")
         ("deadline: <2024-02-29 Thu> DEADLINE: <2024-03-01 Fri>")
         ("closed: [2024-02-29 Thu] DEADLINE: <2024-03-01 Fri>")
         ("DEADLINE: <2024-02-29 Thu> DEADLINE: <2024-03-01 Fri>" "2024-03-01")))
    (let ((file (make-temp-file "orgami-oracle-" nil ".org" (concat "* A\n" line "\n"))))
      (unwind-protect
          (should
           (equal (cons line
                        (seq-filter
                         (lambda (day)
                           (pcase-let ((`(,year ,month ,date)
                                        (mapcar #'string-to-number (split-string day "-"))))
                             (org-agenda-get-day-entries
                              file (list month date year) :deadline :scheduled :timestamp)))
                         '("2024-02-29" "2024-03-01")))
                  (cons line expected)))
        (when-let* ((buffer (find-buffer-visiting file))) (kill-buffer buffer))
        (delete-file file)))))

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

;; Capture templates

(defun orgami-oracle-tests--templates (text)
  "Return the value of `org-capture-templates' that the preferences TEXT stand for."
  (let ((orgami-oracle-settings orgami-oracle-operation-settings))
    (cdr (assq 'org-capture-templates
               (orgami-oracle-translate (orgami-oracle-toml-parse text))))))

(ert-deftest orgami-oracle-capture-translates-a-template ()
  (should (equal (orgami-oracle-tests--templates
                  "[[capture.template]]
name = \"Meeting\"
key = \"m\"
target = { file = \"work.org\", outline = [\"A\", \"B\"] }
keyword = \"TODO\"
tags = [\"x\", \"y\"]
scheduled = \"ask\"
deadline = \"today\"
properties = { Key = \"v\" }
body = \"Text\"
position = \"last-child\"")
                 '(("m" "Meeting" entry (file+olp "work.org" "A" "B")
                    "* TODO %^{Title} :x:y:\nDEADLINE: %t SCHEDULED: %^{SCHEDULED}t
:PROPERTIES:\n:Key:      v\n:END:\nText"
                    :immediate-finish t
                    :before-finalize orgami-oracle-capture--restore-percents)))))

(ert-deftest orgami-oracle-capture-targets ()
  (pcase-dolist (`(,target ,expected)
                 '(("{ file = \"a.org\" }" (file "a.org"))
                   ("{ datetree = \"a.org\" }" (file+olp+datetree "a.org"))
                   ("{ selected = true }" (function org-back-to-heading))))
    (should (equal (nth 3 (car (orgami-oracle-tests--templates
                                (concat "[[capture.template]]\nname = \"A\"\nkey = \"a\"\ntarget = "
                                        target))))
                   expected))))

(ert-deftest orgami-oracle-capture-leaves-out-what-org-cannot-do ()
  (dolist (rest '("target = { selected = true }\nposition = \"by-date-desc\""
                  "target = { ask = true }"))
    (should-not (orgami-oracle-tests--templates
                 (concat "[[capture.template]]\nname = \"A\"\nkey = \"a\"\n" rest))))
  (dolist (rest '("target = { fil = \"a.org\" }" "target = { selected = true }\nkeywrd = \"TODO\""))
    (should-error (orgami-oracle-tests--templates
                   (concat "[[capture.template]]\nname = \"A\"\nkey = \"a\"\n" rest)))))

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

(ert-deftest orgami-oracle-variables-of-a-case ()
  (let ((keys (list (assq :variables orgami-oracle--case-keys))))
    (orgami-oracle--check-keys "x" '(:variables ((org-log-refile time))) keys)
    (dolist (variables '(((org-no-such-variable t)) ((org-log-refile . time)) org-log-refile))
      (should-error (orgami-oracle--check-keys "x" (list :variables variables) keys)))))

(ert-deftest orgami-oracle-question-read-key-by-key-does-not-wait-for-ever ()
  (orgami-oracle-tests--in-org "* Walk\n"
    (should-error (orgami-oracle--call (lambda () (while t (read-char-exclusive))) nil))))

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

;; Links

(defmacro orgami-oracle-tests--linked (texts &rest body)
  "Run BODY with `directory' bound to a workspace below the home directory.
TEXTS is the alist of its files."
  (declare (indent 1) (debug t))
  `(let ((directory (file-name-as-directory (make-temp-file (expand-file-name "~/linked-") t))))
     (unwind-protect
         (progn
           (pcase-dolist (`(,name . ,text) ,texts)
             (make-directory (file-name-directory (expand-file-name name directory)) t)
             (write-region text nil (expand-file-name name directory) nil 'silent))
           ,@body)
       (delete-directory directory t))))

(ert-deftest orgami-oracle-attachments-dump-of-every-field ()
  (require 'org-attach)
  (orgami-oracle-tests--linked
      '(("a.org" . "#+STARTUP: inlineimages
[[attachment:p.png]]
#+ATTR_ORG: :width 7
[[file:p.png]]
* A
:PROPERTIES:
:DIR: d
:END:
** B
[[attachment:p.png]]\n")
        ("p.png" . "")
        ("d/p.png" . ""))
    (let ((dump (orgami-oracle-attachments-dump "w" directory 'p)))
      (should (string-prefix-p "# Written by ./og oracle --update. Do not edit.\nworkspace: w\nprofile: p\n"
                               dump))
      (should (equal (substring dump (string-search "\nfile: " dump)) "
file: a.org
images: shown

link: 2:1 bracket attachment p.png
attached: p.png
image: p.png

link: 4:1 bracket file p.png
image: p.png
width: 7

link: 10:1 bracket attachment p.png
attached: p.png
inherited: d/p.png
image: p.png
")))))

(ert-deftest orgami-oracle-links-dump-of-every-outcome ()
  (orgami-oracle-tests--linked
      '(("a.org" . "[[*Walk]] [[id:x]] [[*Fly]] [[file:c.org]] [[file:d.pdf]] [[file:a.org]] [[.]]
[[file:outside/b.org::/a/]] [[file+sys:a.org]] [[https://a.example]] [[t]] [[n]] [[file:a.org::3]]
* TODO [#A] Walk :a:
:PROPERTIES:
:ID: x
:END:
- b <<t>>
#+NAME: n
b\n")
        ("outside/b.org" . "[[t]] a a\n"))
    (let ((before (orgami-oracle-links--files directory))
          (header "# Written by ./og oracle --update. Do not edit.\nworkspace: w\nprofile: p\nfile: a.org\n"))
      (should (equal (orgami-oracle-links-dump "w" directory 'p)
                     (concat header "
link: a.org 1:1 bracket fuzzy *Walk
opens: a.org 3:1 headline Walk

link: a.org 1:11 bracket id x
opens: a.org 3:1 headline Walk

link: a.org 1:20 bracket fuzzy *Fly
asks: create
fails: No match for fuzzy expression: *Fly

link: a.org 1:29 bracket file c.org
opens: c.org new-file

link: a.org 1:44 bracket file d.pdf
fails: No such file: d.pdf

link: a.org 1:59 bracket file a.org
opens: a.org unmoved

link: a.org 1:74 bracket fuzzy .
asks: create
fails: No match for fuzzy expression: .

link: a.org 2:1 bracket file outside/b.org::/a/
opens: outside/b.org occur 2

link: a.org 2:29 bracket file+sys a.org
system: yes

link: a.org 2:48 bracket https //a.example
external: yes

link: a.org 2:70 bracket fuzzy t
opens: a.org 7:5 target t

link: a.org 2:76 bracket fuzzy n
opens: a.org 8:1 name n

link: a.org 2:82 bracket file a.org::3
opens: a.org 3:1 headline Walk
")))
      (should (equal (replace-regexp-in-string
                      "^link: .*\n" "" (orgami-oracle-links-dump "w" directory 'p t))
                     (concat header "
opens: a.org 3:1 headline

opens: a.org 3:1 headline

asks: create
fails: No match for fuzzy expression

opens: another new-file

fails: No such file

opens: a.org unmoved

asks: create
fails: No match for fuzzy expression

opens: another occur 2

system: yes

external: yes

opens: a.org 7:5 target

opens: a.org 8:1 name

opens: a.org 3:1 headline
")))
      (should-not (string-match-p "Walk\\|example" (orgami-oracle-links-dump "w" directory 'p t)))
      ;; Declining to create a heading, and visiting a file that is not there, write nothing.
      (should (equal (orgami-oracle-links--files directory) before)))))

(ert-deftest orgami-oracle-links-of-two-files-with-one-identifier ()
  "The file read first has the identifier; a letter case that is unknown is looked for here only."
  (orgami-oracle-tests--linked
      '(("a.org" . "[[id:x]] [[id:Y]]\n* A\n:PROPERTIES:\n:ID: y\n:END:\n")
        ("b.org" . "* B\n:PROPERTIES:\n:ID: x\n:END:\n")
        ("c.org" . "[[id:Y]]\n* C\n:PROPERTIES:\n:ID: x\n:END:\n"))
    (let (found)
      (dolist (line (split-string (orgami-oracle-links-dump "w" directory 'p) "\n"))
        (when (string-match-p "\\`\\(?:opens\\|fails\\)" line) (push line found)))
      (should (equal (nreverse found)
                     '("opens: b.org 1:1 headline B" "opens: a.org 2:1 headline A"
                       "fails: Cannot find entry with ID \"Y\""))))
    (let* ((inhibit-message t)
           (files (mapcar (lambda (name) (expand-file-name name directory)) '("c.org" "b.org"))))
      (orgami-oracle-links--read-ids files)
      (should (equal (file-name-nondirectory (org-id-find-id-file "x")) "c.org"))
      (orgami-oracle-links--read-ids (reverse files))
      (should (equal (file-name-nondirectory (org-id-find-id-file "x")) "b.org")))))

;; What Emacs leaves next to a file it edits (README.md, "Beside an edited file"). The harness turns
;; these files off for the cases; the tests below give them back the defaults of Emacs.

(defmacro orgami-oracle-tests--beside (&rest body)
  "Run BODY in a new directory holding f.org, with the files Emacs makes beside an edited one."
  (declare (indent 0) (debug t))
  `(let* ((default-directory
           (file-name-as-directory
            (make-temp-file (expand-file-name "beside-" orgami-oracle-root) t)))
          (create-lockfiles t)
          (auto-save-default t)
          (auto-save-list-file-name nil)
          (make-backup-files t)
          (inhibit-message t))
     (unwind-protect
         (progn (write-region "one\n" nil "f.org" nil 'silent) ,@body)
       (dolist (buffer (buffer-list))
         (when (string-prefix-p default-directory (or (buffer-file-name buffer) ""))
           (with-current-buffer buffer (set-buffer-modified-p nil))
           (kill-buffer buffer)))
       (delete-directory default-directory t))))

(defmacro orgami-oracle-tests--visiting (file &rest body)
  "Visit FILE and run BODY in its buffer, without changing the current directory."
  (declare (indent 1) (debug t))
  `(let ((place default-directory))
     (with-current-buffer (find-file-noselect ,file)
       (setq default-directory place)
       (goto-char (point-max))
       ,@body)))

(defun orgami-oracle-tests--names (&optional directory)
  "Return the names in DIRECTORY, by default the current one."
  (directory-files (or directory default-directory) nil directory-files-no-dot-files-regexp))

(defun orgami-oracle-tests--inode (file)
  "Return the inode of FILE."
  (file-attribute-inode-number (file-attributes file)))

(ert-deftest orgami-oracle-beside-defaults ()
  "The tests below bind the options that the harness changed to these values."
  (dolist (expected '((create-lockfiles . t) (lock-file-name-transforms . nil)
                      (auto-save-default . t) (auto-save-interval . 300) (auto-save-timeout . 30)
                      (delete-auto-save-files . t) (kill-buffer-delete-auto-save-files . nil)
                      (make-backup-files . t) (vc-make-backup-files . nil)
                      (backup-by-copying . nil) (backup-by-copying-when-linked . nil)
                      (backup-by-copying-when-mismatch . t) (file-precious-flag . nil)))
    (should (equal (cons (car expected) (eval (car (get (car expected) 'standard-value)) t))
                   expected))))

(ert-deftest orgami-oracle-beside-lock ()
  "The lock is a link beside the real file, from the first change to the save or the kill."
  (orgami-oracle-tests--beside
    (make-directory "links")
    (make-symbolic-link "../f.org" "links/l.org")
    (orgami-oracle-tests--visiting "links/l.org"
      (should-not (file-symlink-p ".#f.org"))
      (dolist (release (list #'save-buffer (lambda () (set-buffer-modified-p nil)) #'kill-buffer))
        (insert "two\n")
        (should (string-match-p (format "\\`oracle@oracle\\.invalid\\.%d:[1-9][0-9]+\\'" (emacs-pid))
                                (file-symlink-p ".#f.org")))
        (should (eq (file-locked-p "f.org") t))
        (should (equal (orgami-oracle-tests--names "links") '("l.org")))
        (funcall release)
        (should-not (file-symlink-p ".#f.org"))))))

(ert-deftest orgami-oracle-beside-lock-of-another ()
  "When Emacs takes a lock for alive, for abandoned, or for no lock it knows."
  (orgami-oracle-tests--beside
    (orgami-oracle-tests--visiting "f.org"
      (insert "two\n")
      (let ((boot (string-to-number (cadr (split-string (file-symlink-p ".#f.org") ":")))))
        (set-buffer-modified-p nil)
        ;; Process 1 always runs and is not ours; no process has the number 99999999.
        (dolist (case `((other "ann@elsewhere.99999999:1")
                        (other "ann@elsewhere.99999999")
                        (other "ann@@elsewhere.lan.12:1")
                        (other "@.12:1")
                        (other ,(format "ann@oracle.invalid.1:%d" boot))
                        (other ,(format "ann@oracle.invalid.1:%d" (1+ boot)))
                        (other "ann@oracle.invalid.1")
                        (other ,(format "ann@oracle.invalid.1\uf022%d" boot))
                        (abandoned ,(format "ann@oracle.invalid.1:%d" (+ boot 100)))
                        (abandoned "ann@oracle.invalid.99999999:1")
                        (abandoned "ann@oracle.invalid.99999999")
                        (abandoned "ann@oracle.invalid.-5")
                        (unknown "ann")
                        (unknown "ann@oracle")
                        (unknown "ann@oracle.invalid")
                        (unknown "ann@oracle.invalid.12x")
                        (unknown "ann@oracle.invalid.12:")
                        (unknown "ann@oracle.invalid.12:1 ")))
          (pcase-let ((`(,kind ,content) case))
            (dolist (form '(link file))
              (if (eq form 'link)
                  (make-symbolic-link content ".#f.org")
                (let ((coding-system-for-write 'utf-8-unix))
                  (write-region content nil ".#f.org" nil 'silent nil 'excl)))
              (ert-info ((format "%s %S" form case))
                (pcase kind
                  ('other
                   (should (stringp (file-locked-p "f.org")))
                   (should-error (insert "x") :type 'file-locked)
                   (should-not (buffer-modified-p))
                   (delete-file ".#f.org"))
                  ('abandoned
                   ;; Editing takes the lock over without a question.
                   (insert "x")
                   (should (eq (file-locked-p "f.org") t))
                   (set-buffer-modified-p nil))
                  ('unknown
                   ;; Editing goes on without a lock and without a word.
                   (should-error (file-locked-p "f.org"))
                   (insert "x")
                   (set-buffer-modified-p nil)
                   (should (file-attributes ".#f.org"))
                   (delete-file ".#f.org")))
                (should-not (file-attributes ".#f.org"))))))
        ;; Only a regular file can be empty.
        (write-region "" nil ".#f.org" nil 'silent)
        (should-not (file-locked-p "f.org"))
        (should-not (file-attributes ".#f.org"))))))

(ert-deftest orgami-oracle-beside-auto-save ()
  "The auto-save file is beside the name visited, and only counts while newer than the file."
  (orgami-oracle-tests--beside
    (make-directory "links")
    (make-symbolic-link "../f.org" "links/l.org")
    (orgami-oracle-tests--visiting "links/l.org"
      ;; `after-find-file' does this, except in batch mode.
      (auto-save-mode 1)
      (insert "two\n")
      (should (equal (orgami-oracle-tests--names "links") '("l.org")))
      (do-auto-save t)
      (should (equal (orgami-oracle-tests--names "links") '("#l.org#" "l.org")))
      (should (equal (orgami-oracle-tests--names) '(".#f.org" "f.org" "links")))
      (save-buffer)
      (should (equal (orgami-oracle-tests--names "links") '("l.org")))
      ;; Killing the buffer gives the lock back and leaves the auto-save file.
      (insert "three\n")
      (do-auto-save t)
      (kill-buffer))
    (should (equal (orgami-oracle-tests--names "links") '("#l.org#" "l.org")))
    (should-not (file-symlink-p ".#f.org"))
    ;; `recover-file' refuses once the file is as recent, for instance written by orgami.
    (let ((written (file-attribute-modification-time (file-attributes "links/#l.org#"))))
      (dolist (seconds '(0 1))
        (set-file-times "f.org" (time-add written seconds))
        (should (string-match-p "not current"
                                (error-message-string
                                 (should-error (recover-file "links/l.org") :type 'user-error))))))))

(ert-deftest orgami-oracle-beside-saves ()
  "A save writes in place, except the first of a session, which renames the file to its backup."
  (orgami-oracle-tests--beside
    (let ((first (orgami-oracle-tests--inode "f.org"))
          present)
      (orgami-oracle-tests--visiting "f.org"
        (add-hook 'write-region-annotate-functions
                  (lambda (&rest _) (push (file-exists-p "f.org") present) nil) nil t)
        (insert "two\n")
        (save-buffer)
        (should (equal (orgami-oracle-tests--names) '("f.org" "f.org~")))
        (should (equal (orgami-oracle-tests--inode "f.org~") first))
        (let ((second (orgami-oracle-tests--inode "f.org")))
          (should-not (equal second first))
          (insert "three\n")
          (save-buffer)
          (should (equal (orgami-oracle-tests--inode "f.org") second))
          (should (equal (orgami-oracle-tests--inode "f.org~") first))
          ;; Before the first save writes, no file has the name.
          (should (equal present '(t nil)))
          (setq-local file-precious-flag t)
          (insert "four\n")
          (save-buffer)
          (should-not (equal (orgami-oracle-tests--inode "f.org") second)))
        (kill-buffer)))
    (delete-file "f.org~")
    ;; `vc-refresh-state' sets this variable for a file under version control.
    (let ((before (orgami-oracle-tests--inode "f.org")))
      (orgami-oracle-tests--visiting "f.org"
        (setq-local backup-inhibited t)
        (insert "five\n")
        (save-buffer))
      (should (equal (orgami-oracle-tests--names) '("f.org")))
      (should (equal (orgami-oracle-tests--inode "f.org") before)))))

(ert-deftest orgami-oracle-beside-replaced-file ()
  "Emacs notices that another program replaced the file: at the save, or at the first change."
  (orgami-oracle-tests--beside
    (cl-flet ((replace-file (text)
                (write-region text nil "new" nil 'silent)
                (set-file-times "new" (time-add nil 5))
                (rename-file "new" "f.org" t)))
      (orgami-oracle-tests--visiting "f.org"
        (insert "two\n")
        (replace-file "other\n")
        (should-not (verify-visited-file-modtime))
        (should (file-symlink-p ".#f.org"))
        (let (question)
          (cl-letf (((symbol-function 'yes-or-no-p)
                     (lambda (prompt) (setq question prompt) nil)))
            (should-error (save-buffer) :type 'user-error))
          (should (string-match-p "has changed since visited or saved" question)))
        (revert-buffer t t)
        (replace-file "another\n")
        ;; Batch mode cannot ask the question that a session asks here.
        (should (equal (error-message-string (should-error (insert "x")))
                       "Cannot resolve conflict in batch mode"))))))

;; Frozen last too.
(ert-deftest orgami-oracle-zz-letter-case-in-the-agenda ()
  "The agenda binds `case-fold-search' to nil: an item in lower case is on no day.
Neither the deadline nor a plain timestamp is listed, as the line is still a planning line."
  (orgami-oracle-freeze "2024-02-29 10:00")
  (orgami-oracle--write-file
   "letter-case.org"
   (concat "* DEADLINE\nDEADLINE: <2024-02-29 Thu>\n* deadline\ndeadline: <2024-02-29 Thu>\n"
           "* scheduled\nscheduled: <2024-02-29 Thu>\n* closed\nclosed: [2024-02-29 Thu 09:00]\n"
           "* Body\n\ndeadline: <2024-02-29 Thu>\n"))
  (let ((file (expand-file-name "out/letter-case.org" orgami-oracle-root)))
    (should (equal (orgami-oracle-agenda-days file "2024-02-29" 1 '(closed))
                   (concat "\nday: 2024-02-29\n"
                           "item: deadline entry=1 line=2 date=2024-02-29\n"
                           "item: timestamp entry=9 line=11 date=2024-02-29\n")))
    (kill-buffer (find-buffer-visiting file))
    (delete-file file)))

;; Frozen last too.
(ert-deftest orgami-oracle-zz-refused-habit-stops-the-agenda ()
  "Org makes no agenda at all when it would list a habit that it cannot read."
  (orgami-oracle-freeze "2024-02-14 10:00")
  (orgami-oracle--write-file
   "habit.org"
   (concat "* TODO Walk\nSCHEDULED: <2024-02-14 Wed>\n"
           "* TODO Stretch\nSCHEDULED: <2024-02-14 Wed>\n:PROPERTIES:\n:STYLE: habit\n:END:\n"))
  (let ((file (expand-file-name "out/habit.org" orgami-oracle-root)))
    (should (string-match-p
             "has no scheduled repeat period"
             (error-message-string
              (should-error (orgami-oracle-agenda-days file "2024-02-14" 1 nil)))))
    ;; On another day the habit is not listed, so it is not read.
    (should (equal (orgami-oracle-agenda-days file "2024-02-15" 1 nil) ""))
    (kill-buffer (find-buffer-visiting file))
    (delete-file file)))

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
