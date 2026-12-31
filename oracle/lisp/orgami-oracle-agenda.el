;;; orgami-oracle-agenda.el --- Dump what entries mean and what the agenda lists  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The agenda family of the oracle (plan/TESTING.md section 4).  The format of the dumps and of the
;; runs, which are declared in cases/agenda/runs.el, is described in oracle/README.md.

;;; Code:

(require 'org)
(require 'org-agenda)
(require 'org-habit)
(require 'orgami-oracle-settings)
(require 'orgami-oracle-syntax)

(declare-function orgami-oracle--apply-settings "orgami-oracle" (profile extra))
(declare-function orgami-oracle--read-file "orgami-oracle" (name))
(declare-function orgami-oracle--write-file "orgami-oracle" (name text))
(declare-function orgami-oracle-freeze "orgami-oracle" (time))
(defvar orgami-oracle-root)

;;; Settings

(defconst orgami-oracle-agenda-settings
  '((org-use-property-inheritance orgami-oracle-agenda--inherited-properties "property")
    (org-deadline-warning-days orgami-oracle--integer "agenda.deadline_warning_days")
    (org-agenda-skip-scheduled-if-done orgami-oracle--boolean "agenda.skip_scheduled_if_done")
    (org-agenda-skip-deadline-if-done orgami-oracle--boolean "agenda.skip_deadline_if_done")
    (org-agenda-skip-timestamp-if-done orgami-oracle--boolean "agenda.skip_timestamp_if_done")
    (org-scheduled-past-days orgami-oracle--integer "agenda.scheduled_past_days")
    (org-deadline-past-days orgami-oracle--integer "agenda.deadline_past_days")
    (org-agenda-show-future-repeats orgami-oracle-agenda--flag-or "agenda.future_repeats")
    (org-agenda-skip-scheduled-if-deadline-is-shown
     orgami-oracle-agenda--flag-or "agenda.skip_scheduled_if_deadline_is_shown")
    (org-agenda-skip-deadline-prewarning-if-scheduled
     orgami-oracle-agenda--flag-or "agenda.skip_deadline_warning_if_scheduled")
    (org-agenda-sort-notime-is-late orgami-oracle--boolean "agenda.untimed_last")
    (org-agenda-search-headline-for-time orgami-oracle--boolean "agenda.time_in_headline")
    (org-agenda-include-inactive-timestamps
     orgami-oracle--boolean "agenda.inactive_timestamps")
    (calendar-date-style orgami-oracle-agenda--date-style "agenda.diary_date_style")
    (org-habit-preceding-days orgami-oracle--integer "agenda.habit.preceding_days")
    (org-habit-following-days orgami-oracle--integer "agenda.habit.following_days")
    (org-habit-show-habits-only-for-today orgami-oracle--boolean "agenda.habit.only_for_today")
    (org-habit-show-all-today orgami-oracle--boolean "agenda.habit.show_all_today")
    (org-habit-scheduled-past-days orgami-oracle--integer "agenda.habit.past_days"))
  "Rows that replace those of `orgami-oracle-settings' for this family; same format.
They do not concern the operations family, which goes on ignoring them.")

(defun orgami-oracle-agenda--inherited-properties (properties)
  "Return the keys of PROPERTIES, the `property' tables, that are declared inheritable."
  (delq nil (mapcar (lambda (property)
                      (and (orgami-oracle--boolean (gethash "inherit" property :false))
                           (gethash "key" property)))
                    properties)))

(defun orgami-oracle-agenda--flag-or (value)
  "Convert VALUE, a boolean, a number or the name of a symbol of Org."
  (pcase value
    ((pred integerp) value)
    ((and (pred stringp) (or "next" "not-today" "pre-scheduled")) (intern value))
    (_ (orgami-oracle--boolean value))))

(defun orgami-oracle-agenda--date-style (value)
  "Convert VALUE, the name of the order of a date in a diary sexp."
  (pcase value ("american" 'american) ("european" 'european) ("iso" 'iso)
         (_ (error "Unknown style: %S" value))))

(defun orgami-oracle-agenda--setting-lines ()
  "Return one line for each setting whose value in this buffer is not Org's default.
The keywords have lines of their own."
  (mapconcat
   (lambda (row)
     (let* ((variable (car row))
            (standard (get variable 'standard-value)))
       (if (or (memq variable '(org-todo-keywords org-agenda-files))
               (not standard)
               (equal (symbol-value variable) (eval (car standard) t)))
           ""
         (orgami-oracle-syntax--line "setting" (format "%s %S" variable (symbol-value variable))))))
   orgami-oracle-settings
   ""))

;;; Entries

(defun orgami-oracle-agenda--tag-group (tags)
  "Return TAGS as written on a headline, or nil when there is none."
  (and tags (substring-no-properties (org-make-tag-string tags))))

(defun orgami-oracle-agenda--keyword-lines ()
  "Return the lines of the keyword sequences and of the logging marks."
  (concat
   ;; Org keeps one row per keyword, sequence after sequence: a keyword may belong to several.
   (let ((rows org-todo-kwd-alist))
     (mapconcat
      (lambda (names)
        (pcase-let* ((`(,_ ,type ,_ ,first-done . ,_) (car rows))
                     (done (member first-done names)))
          (setq rows (nthcdr (length names) rows))
          (if (null names)
              ""
            (orgami-oracle-syntax--line
             "sequence"
             (string-join `(,(symbol-name type) ,@(butlast names (length done)) "|" ,@done) " ")))))
      org-todo-sets ""))
   (mapconcat
    (lambda (state)
      (orgami-oracle-syntax--line
       "log" (format "%s %s %s" (car state) (or (nth 1 state) "none") (or (nth 2 state) "none"))))
    (reverse org-todo-log-states) "")))

(defun orgami-oracle-agenda--property-line (name values)
  "Return the line of the property NAME of the entry at point, or an empty string.
It gives the line of the headline that holds it, 0 for the file, then its value if VALUES."
  (let ((value (org-entry-get (point) name 'selective))
        (position (if (org-property-inherit-p name)
                      (marker-position org-entry-property-inherited-from)
                    (point))))
    (if (null value)
        ""
      (orgami-oracle-syntax--line
       "property"
       (string-trim-right
        (format "%s %d %s" name
                (if (and position (org-with-point-at position (org-at-heading-p)))
                    (line-number-at-pos position t)
                  0)
                (if values value "")))))))

(defun orgami-oracle-agenda--entry (properties values)
  "Return the block of lines of the headline at point.
PROPERTIES lists the properties to dump, with their values if VALUES."
  (let* ((keyword (org-get-todo-state))
         (tags (org-get-tags))
         (inherited (lambda (tag) (get-text-property 0 'inherited tag))))
    (concat
     "\n"
     (orgami-oracle-syntax--line "entry" (number-to-string (line-number-at-pos nil t)))
     (orgami-oracle-syntax--line "keyword" keyword)
     (orgami-oracle-syntax--line
      "state" (and keyword (if (member keyword org-done-keywords) "done" "active")))
     (orgami-oracle-syntax--line "category" (org-get-category))
     (orgami-oracle-syntax--line
      "priority" (number-to-string
                  (org-get-priority (buffer-substring (point) (line-end-position)))))
     (orgami-oracle-syntax--line
      "tags" (orgami-oracle-agenda--tag-group (seq-remove inherited tags)))
     (orgami-oracle-syntax--line
      "inherited-tags" (orgami-oracle-agenda--tag-group (seq-filter inherited tags)))
     (orgami-oracle-syntax--line "archived" (and (org-in-archived-heading-p) "yes"))
     (orgami-oracle-syntax--line "commented" (and (org-in-commented-heading-p) "yes"))
     (mapconcat (lambda (name) (orgami-oracle-agenda--property-line name values)) properties ""))))

(defun orgami-oracle-agenda-entries (properties values)
  "Return the dump of the entries of the current buffer, after the common header.
PROPERTIES and VALUES are those of `orgami-oracle-agenda--entry'."
  (org-with-wide-buffer
   (let (blocks)
     (goto-char (point-min))
     (while (re-search-forward org-outline-regexp-bol nil t)
       (forward-line 0)
       (push (orgami-oracle-agenda--entry properties values) blocks)
       (end-of-line))
     (concat
      (orgami-oracle-syntax--line "active" (string-join org-not-done-keywords " "))
      (orgami-oracle-syntax--line "done" (string-join org-done-keywords " "))
      (orgami-oracle-agenda--keyword-lines)
      (orgami-oracle-syntax--line "file-tags" (orgami-oracle-agenda--tag-group org-file-tags))
      (orgami-oracle-syntax--line
       "offered-tags"
       (and org-current-tag-alist
            (string-trim (org-tag-alist-to-string org-current-tag-alist))))
      (apply #'concat (nreverse blocks))))))

;;; Agenda

(defun orgami-oracle-agenda--date (day)
  "Return the absolute DAY number as YYYY-MM-DD."
  (pcase-let ((`(,month ,day-of-month ,year) (calendar-gregorian-from-absolute day)))
    (format "%04d-%02d-%02d" year month day-of-month)))

(defun orgami-oracle-agenda--absolute (date)
  "Return the absolute day number of DATE, YYYY-MM-DD."
  (pcase-let ((`(,year ,month ,day) (mapcar #'string-to-number (split-string date "-"))))
    (calendar-absolute-from-gregorian (list month day year))))

(defun orgami-oracle-agenda--offsets (first days)
  "Return the offsets from UTC at noon of the date FIRST and of the last of DAYS days.
Computed by Emacs, they show that the zone of the run is in force."
  (mapconcat (lambda (day)
               (pcase-let ((`(,month ,day-of-month ,year) (calendar-gregorian-from-absolute day)))
                 (format-time-string
                  "%z" (encode-time (list 0 0 12 day-of-month month year nil -1 nil)))))
             (let ((day (orgami-oracle-agenda--absolute first)))
               (list day (+ day days -1)))
             " "))

(defun orgami-oracle-agenda--item (today)
  "Return the line of the agenda item at point; TODAY is an absolute day number."
  (let* ((property (lambda (name) (get-text-property (point) name)))
         (day (funcall property 'day))
         (type (funcall property 'type))
         (date (funcall property 'ts-date))
         (extra (or (funcall property 'extra) ""))
         (marker (funcall property 'org-marker))
         (headline (funcall property 'org-hd-marker))
         (duration (funcall property 'duration))
         (time (funcall property 'time-of-day))
         (keyword (funcall property 'todo-state))
         (text (funcall property 'txt))
         (habit (funcall property 'org-habit-p))
         ;; Agenda reminders exist for today only; on other days the item is there for its own date.
         (reminder (and (member type '("past-scheduled" "deadline" "upcoming-deadline"))
                        (= day today) (/= day date)))
         (kind (pcase type
                 ((or "scheduled" "past-scheduled") (if reminder "scheduled-reminder" "scheduled"))
                 ("deadline" (if reminder "deadline-overdue" "deadline"))
                 ("upcoming-deadline" "deadline-warning")
                 ("block" "range")
                 ((or "timestamp" "sexp" "closed" "clock" "state") type)
                 (_ (error "Unknown agenda type: %S" type)))))
    ;; What the user reads agrees with the distinction made above.  A habit has no such text.
    (unless (or habit
                (eq (and reminder t)
                    (and (string-match-p "\\`\\(?:Sched\\.\\|In \\| *[0-9]+ d\\. ago\\)" extra) t)))
      (error "Unexpected agenda leader %S for a %s item" extra kind))
    (with-current-buffer (marker-buffer marker)
      (org-with-wide-buffer
       (let ((lines (mapcar (lambda (position) (line-number-at-pos position t))
                            ;; Org sets no headline marker for a line %%(...).
                            (list (or headline
                                      (org-with-point-at marker (org-back-to-heading t) (point)))
                                  marker)))
             (diary (progn (goto-char marker) (looking-at-p "<?%%(")))
             ;; The marker of a range is after it.  Org leaves the leader of a habit out.
             (inactive (or (and (equal type "timestamp") (looking-at-p "\\["))
                           (string-prefix-p org-agenda-inactive-leader extra))))
         (concat
          "item: " kind
          (format " entry=%d line=%d" (car lines) (cadr lines))
          (and date (concat " date=" (orgami-oracle-agenda--date date)))
          (and reminder (format " days=%d" (abs (- day date))))
          (and (equal type "block") (string-match "(\\([0-9]+/[0-9]+\\)): " extra)
               (concat " part=" (match-string 1 extra)))
          (and time (format " time=%02d:%02d" (/ time 100) (% time 100)))
          (and duration (format " minutes=%d" duration))
          (and keyword (concat " keyword=" (substring-no-properties keyword)
                               " state=" (if (member keyword org-done-keywords) "done" "active")))
          (and diary " diary=yes")
          (and habit " habit=yes")
          (and inactive " inactive=yes")
          "\n"
          ;; Emacs computes it; the text of any other item is the headline.
          (and (equal type "sexp")
               (orgami-oracle-syntax--line
                "text" (substring-no-properties text)))))))))

(defun orgami-oracle-agenda-days (file first days log)
  "Return the blocks of the agenda of FILE, from the date FIRST and for a number of DAYS.
LOG lists the items of log mode to add, such as `closed'."
  (let ((org-agenda-files (list file))
        (org-agenda-start-on-weekday nil)
        (org-agenda-use-time-grid nil)
        (org-agenda-start-with-log-mode log)
        (org-agenda-window-setup 'current-window)
        (show-message (symbol-function 'message))
        (today (org-today))
        (last-day 0)
        blocks)
    ;; Org skips an entry it cannot read and only says so.
    (cl-letf (((symbol-function 'message)
               (lambda (text &rest arguments)
                 (when (and text (string-match-p "Skipping entry" text))
                   (error "%s" (apply #'format-message text arguments)))
                 (apply show-message text arguments)))
              ;; Org beeps and waits for two seconds at each sexp that fails, on each day.
              ((symbol-function 'beep) #'ignore)
              ((symbol-function 'sleep-for) #'ignore))
      (org-agenda-list nil (orgami-oracle-agenda--absolute first) days))
    (with-current-buffer org-agenda-buffer-name
      (goto-char (point-min))
      (while (not (eobp))
        ;; Headers have no marker.
        (when (get-text-property (point) 'org-marker)
          (let ((day (get-text-property (point) 'day)))
            (unless (= day last-day)
              (push (concat "\nday: " (orgami-oracle-agenda--date day) "\n") blocks)
              (setq last-day day)))
          (push (orgami-oracle-agenda--item today) blocks))
        (forward-line 1))
      (let ((inhibit-read-only t)) (kill-buffer)))
    (apply #'concat (nreverse blocks))))

;;; Habits

(defconst orgami-oracle-agenda--habit-faces
  '((org-habit-clear-face . ?C) (org-habit-clear-future-face . ?c)
    (org-habit-ready-face . ?R) (org-habit-ready-future-face . ?r)
    (org-habit-alert-face . ?A) (org-habit-alert-future-face . ?a)
    (org-habit-overdue-face . ?O) (org-habit-overdue-future-face . ?o)
    (nil . ?-))
  "The letter that stands for each face of a consistency graph.")

(defun orgami-oracle-agenda--habit-refusal (failure)
  "Return the word for the reason why Org does not read a habit; FAILURE is the error."
  (let ((message (error-message-string failure)))
    (cond ((string-match-p "has no scheduled date\\'" message) "not-scheduled")
          ((string-match-p "has no scheduled repeat period" message) "no-repeater")
          ((string-match-p "\\`Invalid duration string" message) "invalid-duration")
          ((string-match-p "scheduled repeat period is less than 1d\\'" message) "short-repeater")
          ((string-match-p "deadline repeat period is less than or equal" message) "short-limit")
          ;; The agenda reads the lines `:STYLE:' only, the other functions also `:STYLE+:'.
          ((string-match-p "\\`Assertion failed: (org-is-habit-p" message) "another-style")
          (t (error "Unexpected refusal of a habit: %S" failure)))))

(defun orgami-oracle-agenda--habit ()
  "Return the block of lines of the habit at point, with its consistency graph of today."
  (let ((habit (condition-case failure
                   (org-habit-parse-todo (point))
                 (error (orgami-oracle-agenda--habit-refusal failure)))))
    (concat
     "\n"
     (orgami-oracle-syntax--line "habit" (number-to-string (line-number-at-pos nil t)))
     (if (stringp habit)
         (orgami-oracle-syntax--line "refused" habit)
       (pcase-let* ((`(,scheduled ,repeat ,deadline ,limit ,done ,type) habit)
                    (moment (current-time))
                    (urgency (org-habit-get-urgency habit))
                    (graph (org-habit-build-graph
                            ;; `org-habit-build-graph' sorts the dates in place.
                            (list scheduled repeat deadline limit (copy-sequence done) type)
                            (time-subtract moment (days-to-time org-habit-preceding-days))
                            moment
                            (time-add moment (days-to-time org-habit-following-days)))))
         (concat
          (orgami-oracle-syntax--line "scheduled" (orgami-oracle-agenda--date scheduled))
          (orgami-oracle-syntax--line "repeater" (format "%s %d" type repeat))
          (and limit (orgami-oracle-syntax--line
                      "limit" (format "%d %s" limit (orgami-oracle-agenda--date deadline))))
          (orgami-oracle-syntax--line
           "done" (mapconcat #'orgami-oracle-agenda--date (sort (copy-sequence done) #'<) " "))
          (orgami-oracle-syntax--line "urgency" (number-to-string urgency))
          (orgami-oracle-syntax--line
           "faces" (mapconcat (lambda (index)
                                (string (cdr (assq (get-text-property index 'face graph)
                                                   orgami-oracle-agenda--habit-faces))))
                              (number-sequence 0 (1- (length graph))) ""))
          (orgami-oracle-syntax--line
           "marks" (replace-regexp-in-string " " "." (substring-no-properties graph)))))))))

(defun orgami-oracle-agenda-habits ()
  "Return the blocks of the habits of the current buffer.
A habit is what `org-agenda-get-scheduled' takes for one."
  (org-with-wide-buffer
   (let ((case-fold-search nil) ; As the agenda does.
         blocks)
     (goto-char (point-min))
     (while (re-search-forward org-outline-regexp-bol nil t)
       (forward-line 0)
       (when (equal "habit" (org-element-property :STYLE (org-element-at-point)))
         (push (orgami-oracle-agenda--habit) blocks))
       (end-of-line))
     (apply #'concat (nreverse blocks)))))

;;; Calendar export

(defun orgami-oracle-agenda--event (calendar)
  "Return the lines of the events of CALENDAR, the text that Org exports for one expression.
What changes from one run to the next, and what orgami writes for any date, is left out."
  (with-temp-buffer
    (insert (string-replace "\r" "" (or calendar "")))
    (goto-char (point-min))
    ;; Long lines are folded.
    (while (re-search-forward "\n[ \t]" nil t) (replace-match ""))
    (let (lines)
      (dolist (line (split-string (buffer-string) "\n" t))
        (unless (string-match-p
                 "\\`\\(?:END\\|UID\\|DTSTAMP\\|DESCRIPTION\\|CATEGORIES\\|COMMENT\\)[:;]" line)
          (push (if (equal line "BEGIN:VEVENT") "vevent:\n" (orgami-oracle-syntax--line "ical" line))
                lines)))
      (apply #'concat (nreverse lines)))))

(defun orgami-oracle-agenda-ical ()
  "Return a block for each diary sexp that Org exports from the current buffer to iCalendar.
It has the text of the expression as Org finds it, then what ox-icalendar writes for it, or
`error' if Emacs fails."
  (require 'ox-icalendar)
  (require 'diary-icalendar)
  ;; It is computed when the library is loaded, by the first run that needs it.
  (setq diary-icalendar-recurring-start-year
        (eval (car (get 'diary-icalendar-recurring-start-year 'standard-value)) t))
  (let* (blocks
         (record (lambda (transcode sexp uid summary)
                   ;; A date that does not exist makes Emacs stop the whole export.
                   (let* ((failed nil)
                          (text (condition-case nil (funcall transcode sexp uid summary)
                                  (error (setq failed t) ""))))
                     (push (concat "\n" (orgami-oracle-syntax--line "expression" sexp)
                                   (if failed "error\n" (orgami-oracle-agenda--event text)))
                           blocks)
                     text))))
    (advice-add 'org-icalendar-transcode-diary-sexp :around record)
    (unwind-protect
        (org-export-as 'icalendar)
      (advice-remove 'org-icalendar-transcode-diary-sexp record))
    (concat
     (orgami-oracle-syntax--line "include-sexps" (format "%S" org-icalendar-include-sexps))
     (orgami-oracle-syntax--line
      "enumeration-days" (format "%S" diary-icalendar-export-sexp-enumeration-days))
     (apply #'concat (nreverse blocks)))))

;;; Runs

(defun orgami-oracle-agenda--read-runs (sources)
  "Return the runs declared in runs.el, checked against SOURCES."
  (let ((runs (car (read-from-string (orgami-oracle--read-file "agenda/runs.el"))))
        (known '(:source :name :profile :settings :properties :now :zone :first :days :log :habits :ical)))
    (dolist (run runs runs)
      (let ((source (plist-get run :source)))
        (unless (member source sources) (error "runs.el: no such source: %S" source))
        (cl-loop for (key) on run by #'cddr
                 unless (memq key known) do (error "runs.el: %s: unknown key %s" source key))
        (unless (file-exists-p (expand-file-name
                                (format "profiles/%s.toml" (plist-get run :profile))
                                orgami-oracle-root))
          (error "runs.el: %s: missing or unknown profile" source))
        (unless (string-match-p "\\`[a-z0-9-]*\\'" (or (plist-get run :name) ""))
          (error "runs.el: %s: invalid name" source))
        (if (or (plist-get run :habits) (plist-get run :ical))
            (when (or (not (plist-get run :now))
                      (seq-some (lambda (key) (plist-member run key))
                                '(:zone :first :days :log :properties)))
              (error "runs.el: %s: the habits and the export need :now, and nothing else of an agenda" source))
          (if (plist-get run :now)
              (unless (and (stringp (plist-get run :first)) (natnump (plist-get run :days))
                           (not (plist-member run :properties)))
                (error "runs.el: %s: an agenda needs :first and :days, and no :properties" source))
            (when (seq-some (lambda (key) (plist-member run key)) '(:zone :first :days :log))
              (error "runs.el: %s: :now is missing" source))))))))

(defun orgami-oracle-agenda--dump-name (run)
  "Return the name of the dump of RUN."
  (concat (plist-get run :source)
          (and (plist-get run :name) (concat "." (plist-get run :name)))
          (cond ((plist-get run :habits) ".habits") ((plist-get run :ical) ".ical")
                ((plist-get run :now) ".agenda") (t ".entries"))))

(defun orgami-oracle-agenda-runs ()
  "Return every run: those of runs.el, and one of the entries for each other source."
  (let* ((root (expand-file-name "agenda/" orgami-oracle-root))
         (sources (sort (mapcar (lambda (file) (file-relative-name file root))
                                (directory-files-recursively root "\\.org\\'"))
                        #'string<))
         (runs (orgami-oracle-agenda--read-runs sources)))
    (dolist (source sources)
      (let ((run (list :source source :profile 'org-defaults)))
        (unless (member (orgami-oracle-agenda--dump-name run)
                        (mapcar #'orgami-oracle-agenda--dump-name runs))
          (push run runs))))
    (let ((names (mapcar #'orgami-oracle-agenda--dump-name runs)))
      (unless (equal names (seq-uniq names)) (error "runs.el: two runs write the same dump")))
    runs))

(defun orgami-oracle-agenda--run (run)
  "Write the dump of RUN."
  (let* ((source (plist-get run :source))
         (settings (plist-get run :settings))
         (now (plist-get run :now))
         (habits (plist-get run :habits))
         (ical (plist-get run :ical))
         (zone (or (plist-get run :zone) "UTC"))
         (file (expand-file-name (concat "agenda/" source) orgami-oracle-root))
         buffer)
    ;; A rule such as CET-1CEST,M3.5.0,M10.5.0/3 needs no time zone files.
    (setenv "TZ" zone)
    (orgami-oracle--apply-settings (plist-get run :profile) settings)
    (orgami-oracle-freeze (or now "2024-02-29 14:05"))
    ;; Org never empties it, and its keys do not have the style of the dates.
    (clrhash org--diary-sexp-entry-cache)
    (setq buffer (find-file-noselect file))
    (with-current-buffer buffer
      (orgami-oracle--write-file
       (concat "agenda/" (orgami-oracle-agenda--dump-name run))
       (concat
        "# Written by ./og oracle --update. Do not edit.\n"
        (orgami-oracle-syntax--line "source" source)
        (orgami-oracle-syntax--line "profile" (symbol-name (plist-get run :profile)))
        (and now (orgami-oracle-syntax--line "now" now))
        (and now
             (not habits)
             (not ical)
             (concat (orgami-oracle-syntax--line "zone" zone)
                     (orgami-oracle-syntax--line
                      "offsets" (orgami-oracle-agenda--offsets (plist-get run :first)
                                                               (plist-get run :days)))
                     (orgami-oracle-syntax--line "first" (plist-get run :first))
                     (orgami-oracle-syntax--line "days" (number-to-string (plist-get run :days)))
                     (orgami-oracle-syntax--line
                      "log-mode" (and (plist-get run :log)
                                      (mapconcat #'symbol-name (plist-get run :log) " ")))))
        (orgami-oracle-agenda--setting-lines)
        (cond
         (habits (orgami-oracle-agenda-habits))
         (ical (orgami-oracle-agenda-ical))
         (now (orgami-oracle-agenda-days file (plist-get run :first) (plist-get run :days)
                                         (plist-get run :log)))
         (t (orgami-oracle-agenda-entries
             (or (plist-get run :properties) org-use-property-inheritance)
             ;; Fixtures may stand for a real file: their dumps do not repeat the values.
             (not (string-prefix-p "fixtures/" source))))))))
    (kill-buffer buffer)))

(defun orgami-oracle-agenda-run-all (&optional names)
  "Write the dump of every run, or only those called NAMES."
  (let* ((orgami-oracle-settings
          (mapcar (lambda (row) (or (assq (car row) orgami-oracle-agenda-settings) row))
                  orgami-oracle-settings))
         ;; Each run starts from the values Org has when it is loaded.
         (initial (cl-loop for (variable) in orgami-oracle-settings
                           when (boundp variable)
                           collect (cons variable (default-value variable)))))
    (dolist (run (orgami-oracle-agenda-runs))
      (when (or (null names) (member (orgami-oracle-agenda--dump-name run) names))
        (pcase-dolist (`(,variable . ,value) initial)
          (set-default variable value))
        (condition-case failure
            (orgami-oracle-agenda--run run)
          (error (error "%s: %s" (orgami-oracle-agenda--dump-name run)
                        (error-message-string failure))))))))

(provide 'orgami-oracle-agenda)
;;; orgami-oracle-agenda.el ends here
