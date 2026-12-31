;;; orgami-oracle-settings.el --- Org variables from orgami preferences  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; One table, `orgami-oracle-settings', drives both the translation of a preferences file into
;; Org variables and the dump of Org's defaults.  To support a setting, fill in its row.

;;; Code:

(require 'calendar)
(require 'org-clock)
(require 'org-duration)
(require 'orgami-oracle-toml)

(defconst orgami-oracle-settings
  '((org-directory)
    (org-agenda-files)
    (org-todo-keywords orgami-oracle--todo-keywords "todo.sequence" "todo.keyword")
    (org-todo-keyword-faces)
    (org-enforce-todo-dependencies orgami-oracle--boolean "todo.enforce_dependencies")
    (org-enforce-todo-checkbox-dependencies orgami-oracle--boolean
                                            "todo.enforce_checkbox_dependencies")
    (org-todo-repeat-to-state orgami-oracle--repeat-to-state "todo.repeat_to_state")
    (org-checkbox-hierarchical-statistics orgami-oracle--boolean "checkboxes.hierarchical")
    (org-tag-alist)
    (org-tag-persistent-alist)
    (org-group-tags orgami-oracle--boolean "tags.group_search")
    (org-use-tag-inheritance orgami-oracle--boolean "tags.inherit")
    (org-tags-exclude-from-inheritance orgami-oracle--string-list "tags.exclude_from_inheritance")
    (org-tags-column orgami-oracle--integer "tags.column")
    (org-priority-highest orgami-oracle--priority "priorities.highest")
    (org-priority-lowest orgami-oracle--priority "priorities.lowest")
    (org-priority-default orgami-oracle--priority "priorities.default")
    (org-log-done orgami-oracle--logging "log.done")
    (org-log-into-drawer orgami-oracle--drawer "log.into_drawer")
    (org-log-reschedule orgami-oracle--logging "log.reschedule")
    (org-log-redeadline orgami-oracle--logging "log.redeadline")
    (org-log-repeat orgami-oracle--logging "log.repeat")
    (org-log-states-order-reversed orgami-oracle--boolean "log.states_order_reversed")
    (org-clock-into-drawer orgami-oracle--clock-drawer "log.clock_into_drawer")
    (org-log-refile orgami-oracle--logging "log.refile")
    (org-log-note-clock-out orgami-oracle--boolean "log.clock_out_note")
    (org-log-done-with-time orgami-oracle--boolean "log.done_with_time")
    (org-closed-keep-when-no-todo orgami-oracle--boolean "log.keep_closed")
    (org-clock-out-remove-zero-time-clocks orgami-oracle--boolean "clock.remove_zero")
    (org-clock-rounding-minutes orgami-oracle--integer "clock.rounding_minutes")
    (org-clock-out-when-done orgami-oracle--boolean "clock.out_when_done")
    (org-clock-in-switch-to-state orgami-oracle--drawer "clock.in_state")
    (org-clock-out-switch-to-state orgami-oracle--drawer "clock.out_state")
    (org-clock-ask-before-exiting)
    (org-property-format orgami-oracle--string "format.property_format")
    (org-adapt-indentation orgami-oracle--boolean "format.adapt_indentation")
    (org-blank-before-new-entry orgami-oracle--blank-before "format.blank_before_new_entry")
    (org-list-indent-offset orgami-oracle--integer "format.list_indent_offset")
    (org-duration-format orgami-oracle--duration-format "format.duration_display")
    (org-duration-units orgami-oracle--duration-units
                        "durations.hours_per_day" "durations.days_per_week")
    (org-id-method)
    (org-id-link-to-org-use-id orgami-oracle--boolean "ids.link_with_id")
    (org-link-file-path-type orgami-oracle--file-paths "links.file_paths")
    (org-return-follows-link)
    (org-mouse-1-follows-link)
    (org-image-actual-width)
    (org-cycle-hide-drawer-startup)
    (org-cycle-hide-block-startup)
    (org-src-fontify-natively)
    (org-fontify-done-headline)
    (org-hide-leading-stars)
    (org-startup-folded)
    (org-read-date-prefer-future orgami-oracle--boolean "dates.prefer_future")
    (org-agenda-timegrid-use-ampm)
    (org-global-properties)
    (org-use-property-inheritance)
    (org-deadline-warning-days)
    (org-agenda-skip-scheduled-if-done)
    (org-agenda-skip-deadline-if-done)
    (org-agenda-skip-timestamp-if-done)
    (org-scheduled-past-days)
    (org-deadline-past-days)
    (org-agenda-show-future-repeats)
    (org-agenda-skip-scheduled-if-deadline-is-shown)
    (org-agenda-skip-deadline-prewarning-if-scheduled)
    (org-agenda-sort-notime-is-late)
    (org-agenda-search-headline-for-time)
    (org-agenda-include-inactive-timestamps)
    (org-agenda-start-on-weekday)
    (org-agenda-weekend-days)
    (org-agenda-span)
    (calendar-date-style)
    (org-agenda-dim-blocked-tasks)
    (org-habit-preceding-days)
    (org-habit-following-days)
    (org-habit-show-habits-only-for-today)
    (org-habit-show-all-today)
    (org-habit-scheduled-past-days)
    (org-agenda-custom-commands)
    (org-stuck-projects)
    (org-agenda-show-inherited-tags)
    (org-agenda-sorting-strategy)
    (org-capture-templates)
    (org-refile-targets)
    (org-reverse-note-order orgami-oracle--reverse-order "refile.position")
    (org-refile-use-outline-path)
    (org-refile-target-verify-function)
    (org-archive-location orgami-oracle--string "archive.location")
    (org-archive-save-context-info orgami-oracle--archive-context "archive.context")
    (org-archive-mark-done orgami-oracle--boolean "archive.mark_done")
    (org-archive-subtree-add-inherited-tags orgami-oracle--archive-tags "archive.inherited_tags")
    (org-archive-reversed-order orgami-oracle--boolean "archive.newest_first")
    (org-archive-file-header-format orgami-oracle--archive-header "archive.file_header")
    (org-roam-directory)
    (org-roam-dailies-directory))
  "Org variables of plan/CONFIG.md section 12, in its order.
Each row is (VARIABLE CONVERTER KEY...).  CONVERTER receives the value of each preference KEY,
nil for an absent one, and returns the value of VARIABLE; it is called when at least one KEY is
present and must fail on a value it does not know.  A row without CONVERTER is only dumped.")

(defun orgami-oracle-translate (preferences)
  "Return the alist (VARIABLE . VALUE) that PREFERENCES, a TOML table, stand for."
  (let (result)
    (pcase-dolist (`(,variable ,converter . ,keys) orgami-oracle-settings)
      (when converter
        (let ((values (mapcar (lambda (key) (orgami-oracle-toml-get preferences key)) keys)))
          (when (delq nil (copy-sequence values))
            (push (cons variable
                        (condition-case failure
                            (apply converter values)
                          (error (error "%s: %s" (string-join keys ", ")
                                        (error-message-string failure)))))
                  result)))))
    (nreverse result)))

(defun orgami-oracle-check-translated (table &optional prefix)
  "Fail if TABLE holds a key that no row of `orgami-oracle-settings' translates.
PREFIX is the path of TABLE.  Used for the settings a case asks for by name."
  (maphash
   (lambda (key value)
     (let ((path (if prefix (concat prefix "." key) key)))
       (cond ((seq-some (lambda (row) (member path (cddr row))) orgami-oracle-settings))
             ((hash-table-p value) (orgami-oracle-check-translated value path))
             (t (error "Setting %s is not translated; see `orgami-oracle-settings'" path)))))
   table))

(defconst orgami-oracle-variables-not-customized '(org-agenda-include-inactive-timestamps)
  "Variables that Org makes with `defvar' and not with `defcustom'.
Nothing declares their default: it is the value that they have before any run changes it.")

(defun orgami-oracle-default-lines ()
  "Return Org's default for each variable, one line `VARIABLE VALUE' each, as a string."
  (mapconcat
   (lambda (row)
     (let* ((variable (car row))
            (standard (get variable 'standard-value))
            (print-escape-newlines t)
            (print-escape-control-characters t)
            print-length print-level)
       (cond (standard (format "%s %S\n" variable (eval (car standard) t)))
             ((memq variable orgami-oracle-variables-not-customized)
              (format "%s %S\n" variable (symbol-value variable)))
             ((boundp variable) (error "%s has no declared default" variable))
             (t (format "# %s is not a variable of Org\n" variable)))))
   orgami-oracle-settings
   ""))

;;; Converters

(defun orgami-oracle--boolean (value)
  "Convert the TOML boolean VALUE."
  (pcase value ('t t) (:false nil) (_ (error "Not a boolean: %S" value))))

(defun orgami-oracle--integer (value)
  "Check the integer VALUE."
  (if (integerp value) value (error "Not an integer: %S" value)))

(defun orgami-oracle--string (value)
  "Check the string VALUE."
  (if (stringp value) value (error "Not a string: %S" value)))

(defun orgami-oracle--string-list (value)
  "Convert the array of strings VALUE."
  (mapcar #'orgami-oracle--string (if (vectorp value) value (error "Not an array: %S" value))))

(defun orgami-oracle--logging (value)
  "Convert the logging mode VALUE."
  (pcase value ("none" nil) ("time" 'time) ("note" 'note) (_ (error "Unknown mode: %S" value))))

(defun orgami-oracle--drawer (value)
  "Convert the drawer name VALUE; empty means no drawer."
  (if (equal value "") nil (orgami-oracle--string value)))

(defun orgami-oracle--clock-drawer (value)
  "Convert VALUE, a drawer name, a number of lines or a boolean.
True means the drawer of the log, and a number that drawer from so many clock lines on."
  (cond ((stringp value) (orgami-oracle--drawer value))
        ((integerp value) value)
        (t (orgami-oracle--boolean value))))

(defun orgami-oracle--repeat-to-state (value)
  "Convert VALUE, a keyword, \"previous\" or nothing."
  (pcase value ("" nil) ("previous" t) (_ (orgami-oracle--string value))))

(defun orgami-oracle--reverse-order (value)
  "Convert VALUE, the place of a refiled entry."
  (pcase value ("last-child" nil) ("first-child" t) (_ (error "Unknown place: %S" value))))

(defun orgami-oracle--archive-context (value)
  "Convert the array of names VALUE to symbols."
  (mapcar (lambda (name)
            (if (member name '("time" "file" "olpath" "olid" "category" "todo" "itags" "ltags"))
                (intern name)
              (error "Unknown context: %S" name)))
          (orgami-oracle--string-list value)))

(defun orgami-oracle--archive-tags (value)
  "Convert VALUE, when inherited tags are written."
  (pcase value
    ("never" nil) ("same-file" 'infile) ("always" t) (_ (error "Unknown word: %S" value))))

(defun orgami-oracle--archive-header (value)
  "Convert the boolean VALUE; true means the header that Org has by default."
  (when (orgami-oracle--boolean value)
    (eval (car (get 'org-archive-file-header-format 'standard-value)) t)))

(defun orgami-oracle--priority (value)
  "Convert the priority VALUE, a capital letter or a number written as a string."
  (let ((case-fold-search nil))
    (cond ((string-match-p "\\`[A-Z]\\'" value) (string-to-char value))
          ((string-match-p "\\`[0-9]+\\'" value) (string-to-number value))
          (t (error "Not a priority: %S" value)))))

(defun orgami-oracle--file-paths (value)
  "Convert VALUE, how the path of a file is written in a link."
  (pcase value ("relative" 'relative) ("absolute" 'absolute) (_ (error "Unknown: %S" value))))

(defun orgami-oracle--blank-before (value)
  "Convert the blank-line rule VALUE."
  (let ((rule (pcase value
                ("auto" 'auto) ("always" t) ("never" nil) (_ (error "Unknown rule: %S" value)))))
    `((heading . ,rule) (plain-list-item . ,rule))))

(defun orgami-oracle--duration-format (value)
  "Convert VALUE, how a duration is shown."
  (pcase value
    ("h:mm" 'h:mm)
    ("d h:mm" '(("d") (special . h:mm)))
    ("decimal" '(("h") (special . 2)))
    (_ (error "Unknown duration display: %S" value))))

(defun orgami-oracle--duration-units (hours days)
  "Return the units with days of HOURS hours and weeks of DAYS such days, nil for Org's.
A case calls `org-duration-set-regexps' first, as Org asks for."
  (let ((day (* 60 (if hours (orgami-oracle--integer hours) 24))))
    `(("min" . 1) ("h" . 60)
      ("d" . ,day) ("w" . ,(* day (if days (orgami-oracle--integer days) 7)))
      ,@(seq-filter (lambda (unit) (member (car unit) '("m" "y")))
                    (eval (car (get 'org-duration-units 'standard-value)) t)))))

(defun orgami-oracle--todo-keywords (sequences keywords)
  "Convert SEQUENCES and the per-keyword table KEYWORDS."
  (mapcar
   (lambda (sequence)
     (let ((words (lambda (name)
                    (mapcar (lambda (word) (orgami-oracle--todo-keyword word keywords))
                            (orgami-oracle--string-list (gethash name sequence))))))
       `(,(pcase (gethash "type" sequence "sequence")
            ("sequence" 'sequence) ("type" 'type) (other (error "Unknown type: %S" other)))
         ,@(funcall words "active") "|" ,@(funcall words "done"))))
   (or sequences
       (gethash "sequence"
                (gethash "todo"
                         (orgami-oracle-toml-parse
                          "[[todo.sequence]]\nactive = [\"TODO\"]\ndone = [\"DONE\"]"))))))

(defun orgami-oracle--todo-keyword (word keywords)
  "Return WORD in the notation of `org-todo-keywords', such as \"WAIT(w@/!)\".
KEYWORDS maps a word to its key and logging marks."
  (let* ((options (or (and keywords (gethash word keywords)) (make-hash-table)))
         (mark (lambda (name)
                 (pcase (gethash name options "none")
                   ("none" "") ("time" "!") ("note" "@")
                   (other (error "Unknown mode: %S" other)))))
         (enter (funcall mark "log_enter"))
         (leave (funcall mark "log_leave"))
         (inside (concat (gethash "key" options "")
                         enter
                         (unless (equal leave "") (concat "/" leave)))))
    (if (equal inside "") word (format "%s(%s)" word inside))))

(provide 'orgami-oracle-settings)
;;; orgami-oracle-settings.el ends here
