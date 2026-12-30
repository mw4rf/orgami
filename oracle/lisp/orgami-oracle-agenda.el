;;; orgami-oracle-agenda.el --- Dump what entries mean and what the agenda lists  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The agenda family of the oracle (plan/TESTING.md section 4).  The format of the dumps and of the
;; runs, which are declared in cases/agenda/runs.el, is described in oracle/README.md.

;;; Code:

(require 'org)
(require 'org-agenda)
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
    (calendar-date-style orgami-oracle-agenda--date-style "agenda.diary_date_style"))
  "Rows that replace those of `orgami-oracle-settings' for this family; same format.
They do not concern the operations family, which goes on ignoring them.")

(defun orgami-oracle-agenda--inherited-properties (properties)
  "Return the keys of PROPERTIES, the `property' tables, that are declared inheritable."
  (delq nil (mapcar (lambda (property)
                      (and (orgami-oracle--boolean (gethash "inherit" property :false))
                           (gethash "key" property)))
                    properties)))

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
    ;; What the user reads agrees with the distinction made above.
    (unless (eq (and reminder t)
                (and (string-match-p "\\`\\(?:Sched\\.\\|In \\| *[0-9]+ d\\. ago\\)" extra) t))
      (error "Unexpected agenda leader %S for a %s item" extra kind))
    (with-current-buffer (marker-buffer marker)
      (org-with-wide-buffer
       (let ((lines (mapcar (lambda (position) (line-number-at-pos position t))
                            ;; Org sets no headline marker for a line %%(...).
                            (list (or headline
                                      (org-with-point-at marker (org-back-to-heading t) (point)))
                                  marker)))
             (diary (progn (goto-char marker) (looking-at-p "<?%%("))))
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

;;; Runs

(defun orgami-oracle-agenda--read-runs (sources)
  "Return the runs declared in runs.el, checked against SOURCES."
  (let ((runs (car (read-from-string (orgami-oracle--read-file "agenda/runs.el"))))
        (known '(:source :name :profile :settings :properties :now :zone :first :days :log)))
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
        (if (plist-get run :now)
            (unless (and (stringp (plist-get run :first)) (natnump (plist-get run :days))
                         (not (plist-member run :properties)))
              (error "runs.el: %s: an agenda needs :first and :days, and no :properties" source))
          (when (seq-some (lambda (key) (plist-member run key)) '(:zone :first :days :log))
            (error "runs.el: %s: :now is missing" source)))))))

(defun orgami-oracle-agenda--dump-name (run)
  "Return the name of the dump of RUN."
  (concat (plist-get run :source)
          (and (plist-get run :name) (concat "." (plist-get run :name)))
          (if (plist-get run :now) ".agenda" ".entries")))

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
        (and now
             (concat (orgami-oracle-syntax--line "now" now)
                     (orgami-oracle-syntax--line "zone" zone)
                     (orgami-oracle-syntax--line
                      "offsets" (orgami-oracle-agenda--offsets (plist-get run :first)
                                                               (plist-get run :days)))
                     (orgami-oracle-syntax--line "first" (plist-get run :first))
                     (orgami-oracle-syntax--line "days" (number-to-string (plist-get run :days)))
                     (orgami-oracle-syntax--line
                      "log-mode" (and (plist-get run :log)
                                      (mapconcat #'symbol-name (plist-get run :log) " ")))))
        (orgami-oracle-agenda--setting-lines)
        (if now
            (orgami-oracle-agenda-days file (plist-get run :first) (plist-get run :days)
                                       (plist-get run :log))
          (orgami-oracle-agenda-entries
           (or (plist-get run :properties) org-use-property-inheritance)
           ;; Fixtures may stand for a real file: their dumps do not repeat the values.
           (not (string-prefix-p "fixtures/" source)))))))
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
