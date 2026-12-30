;;; orgami-oracle.el --- Run Org commands on cases and record the result  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; Started by oracle/run.sh, never by hand, in a temporary directory that holds copies of what it
;; needs: lisp/, profiles/, cases/, syntax/, agenda/, links/, tasks/,
;; attachments/, groups/ and out/.  It never knows the path of the repository.
;; See oracle/README.md.

;;; Code:

(defvar orgami-oracle-root (file-name-as-directory (file-truename default-directory))
  "The temporary directory.")

(defun orgami-oracle--check-isolation ()
  "Fail unless the home and Emacs directories are inside the temporary directory."
  (dolist (directory (list "~/" user-emacs-directory))
    (unless (string-prefix-p orgami-oracle-root (file-truename (expand-file-name directory)))
      (error "Not isolated: %s is outside the temporary directory" directory))))

;; Before anything is loaded: from here on, Emacs cannot reach the user's files through `~'.
(orgami-oracle--check-isolation)

;; Native-compiled Lisp calls primitives directly.  It honours the advice that freezes the clock only
;; through trampolines, which Emacs compiles at run time with a C tool chain; without them it ignores
;; the advice silently.  Byte code always honours it, so Org is loaded as byte code.
(defvar load-no-native)
(defvar native-comp-jit-compilation)
(defvar native-comp-enable-subr-trampolines)
(setq load-no-native t
      native-comp-jit-compilation nil
      native-comp-enable-subr-trampolines nil)

;; Whatever the locale of the machine.
(set-language-environment "UTF-8")
(prefer-coding-system 'utf-8-unix)
;; A UTF-8 locale, as on a user's machine: under the C locale a combining mark counts one
;; column and tags are aligned too far.  Messages keep their plain quotes.
(setq text-quoting-style 'grave)
(setq system-time-locale "C"
      user-full-name "Oracle"
      user-login-name "oracle"
      user-mail-address "oracle@example.invalid"
      system-name "oracle.invalid"
      create-lockfiles nil
      make-backup-files nil
      auto-save-default nil
      enable-local-variables nil)

(add-to-list 'load-path (expand-file-name "lisp" orgami-oracle-root))
(require 'org)
(require 'org-agenda)
(require 'org-archive)
(require 'org-capture)
(require 'org-clock)
(require 'org-id)
(require 'org-refile)
(require 'orgami-oracle-toml)
(require 'orgami-oracle-settings)
(require 'orgami-oracle-syntax)
(require 'orgami-oracle-agenda)
(require 'orgami-oracle-capture)
(require 'orgami-oracle-attachments)
(require 'orgami-oracle-links)
(require 'orgami-oracle-tasks)
(require 'orgami-oracle-groups)

;;; Clock

(defvar orgami-oracle--now nil
  "The frozen time, or nil while the clock runs.")

(defconst orgami-oracle--clock-readers
  '((current-time-string . 0) (current-time-zone . 0) (decode-time . 0) (float-time . 0)
    (time-convert . 0) (format-time-string . 1)
    (time-add . 0) (time-add . 1) (time-subtract . 0) (time-subtract . 1)
    (time-less-p . 0) (time-less-p . 1))
  "Primitives that read the clock when a time argument is nil, with the index of the argument.")

(defun orgami-oracle-freeze (time)
  "Stop the clock at TIME, \"YYYY-MM-DD HH:MM\" with optional seconds, and check that it holds."
  (unless (string-match-p
           "\\`[0-9]\\{4\\}-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]\\(?::[0-9][0-9]\\)?\\'"
           time)
    (error "Not a time: %S" time))
  (let* ((full (if (= (length time) 16) (concat time ":00") time))
         (now (time-convert (encode-time (parse-time-string full)) 'list)))
    (unless (equal (format-time-string "%F %T" now) full)
      (error "No such time: %s" time))
    (setq orgami-oracle--now now)
    (advice-add 'current-time :override (lambda () (copy-sequence orgami-oracle--now)))
    (pcase-dolist (`(,function . ,index) orgami-oracle--clock-readers)
      (advice-add function :filter-args
                  (lambda (arguments)
                    (let ((all (append arguments
                                       (make-list (max 0 (- (1+ index) (length arguments))) nil))))
                      (unless (nth index all)
                        (setf (nth index all) orgami-oracle--now))
                      all))
                  `((name . ,(format "orgami-oracle-%d" index)))))
    (orgami-oracle--check-clock full)))

(defun orgami-oracle--check-clock (expected)
  "Fail unless every way to read the time gives EXPECTED, \"YYYY-MM-DD HH:MM:SS\"."
  (let ((now orgami-oracle--now)
        (show (lambda (time) (format-time-string "%F %T" time))))
    (pcase-dolist
        (`(,name . ,seen)
         `((current-time . ,(funcall show (current-time)))
           (format-time-string . ,(format-time-string "%F %T"))
           (float-time . ,(funcall show (float-time)))
           (decode-time . ,(funcall show (encode-time (decode-time))))
           (current-time-string . ,(funcall show (date-to-time (current-time-string))))
           (time-since . ,(funcall show (time-add now (time-since now))))
           (org-current-time . ,(funcall show (org-current-time)))
           (org-current-effective-time . ,(funcall show (org-current-effective-time)))
           (org-today . ,(concat (format-time-string "%F" (org-time-from-absolute (org-today)))
                                 (substring expected 10)))))
      (unless (equal seen expected)
        (error "The clock is not frozen: %s gives %s instead of %s" name seen expected)))))

;;; Files

(defun orgami-oracle--read-file (name)
  "Return the text of the UTF-8 file NAME, relative to the temporary directory."
  (with-temp-buffer
    (let ((coding-system-for-read 'utf-8-unix))
      (insert-file-contents (expand-file-name name orgami-oracle-root)))
    (buffer-string)))

(defun orgami-oracle--write-file (name text)
  "Write TEXT to the file NAME, relative to the output directory."
  (let ((file (expand-file-name name (expand-file-name "out" orgami-oracle-root)))
        (coding-system-for-write 'utf-8-unix))
    (make-directory (file-name-directory file) t)
    (write-region text nil file nil 'silent)))

(defconst orgami-oracle--step-keys
  `((:file . string-or-null-p)
    (:target . string-or-null-p)
    (:at . string-or-null-p)
    (:command . commandp)
    (:arguments . listp)
    (:prefix . ,(lambda (prefix) (or (null prefix) (integerp prefix) (consp prefix))))
    (:input . string-or-null-p)
    (:note . ,(lambda (note) (or (stringp note) (memq note '(nil cancel)))))
    (:type . string-or-null-p)
    (:fails . string-or-null-p)
    (:time . string-or-null-p))
  "Keys of a step, with the test of their value.")

(defconst orgami-oracle--case-keys
  `((:time . stringp)
    (:settings . string-or-null-p)
    (:variables . ,(lambda (pairs)
                     (and (listp pairs)
                          (seq-every-p (lambda (pair)
                                         (and (= (length pair) 2) (custom-variable-p (car pair))))
                                       pairs))))
    (:profiles . ,(lambda (profiles) (and (consp profiles) (seq-every-p #'symbolp profiles))))
    (:ids . ,(lambda (ids) (and (listp ids) (seq-every-p #'stringp ids))))
    (:unchanged . booleanp)
    (:steps . listp))
  "Keys of a case as a whole, with the test of their value.")

(defun orgami-oracle--check-keys (where plist keys)
  "Fail unless PLIST, found in WHERE, holds valid values for some of KEYS and nothing else."
  (unless (plistp plist) (error "%s: not a property list" where))
  (cl-loop for (key) on plist by #'cddr
           unless (assq key keys) do (error "%s: unknown key %s" where key))
  (pcase-dolist (`(,key . ,valid) keys)
    (unless (funcall valid (plist-get plist key))
      (error "%s: missing or invalid %s" where key))))

(defun orgami-oracle--read-case (name)
  "Return the property list of the case NAME, always with `:steps'.
It is read as data, never evaluated.  A case without `:steps' is itself its only step."
  (let* ((text (orgami-oracle--read-file (format "cases/%s/case.el" name)))
         (form (read-from-string text))
         (case (car form)))
    (unless (string-match-p "\\`\\(?:[ \t\n]\\|;.*\n\\)*\\'" (substring text (cdr form)))
      (error "%s: text after the property list" name))
    (unless (and (plistp case) (plist-member case :target))
      (error "%s: not a property list with :target" name))
    (if (plist-get case :steps)
        ;; Beside the steps, only the default target; a step may name its own.
        (progn
          (orgami-oracle--check-keys
           name case `((:target . string-or-null-p) ,@orgami-oracle--case-keys))
          (dolist (step (plist-get case :steps))
            (orgami-oracle--check-keys (format "%s, a step" name) step orgami-oracle--step-keys)))
      (orgami-oracle--check-keys name case (append orgami-oracle--case-keys
                                                   orgami-oracle--step-keys)))
    (dolist (profile (plist-get case :profiles))
      (unless (file-exists-p (expand-file-name (format "profiles/%s.toml" profile)
                                               orgami-oracle-root))
        (error "%s: unknown profile %s" name profile)))
    (if (plist-get case :steps) case (plist-put case :steps (list case)))))

;;; Actions

(defun orgami-oracle--apply-settings (profile extra)
  "Set the Org variables of PROFILE, completed by the TOML text EXTRA of a case."
  (let ((extra (orgami-oracle-toml-parse (or extra "")))
        (preferences (orgami-oracle-toml-parse
                      (orgami-oracle--read-file (format "profiles/%s.toml" profile)))))
    (orgami-oracle-check-translated extra)
    (pcase-dolist (`(,variable . ,value)
                   (orgami-oracle-translate (orgami-oracle-toml-merge preferences extra)))
      (set-default variable value))))

(defun orgami-oracle--go-to-target (target &optional at)
  "Move to the only headline whose title is TARGET, or to the start of the file when it is nil.
AT is text of that entry, children excluded, found once, in which a bar marks the cursor."
  (goto-char (point-min))
  (when target
    (let (found)
      (org-map-entries (lambda ()
                         (when (equal (org-get-heading t t t t) target)
                           (push (point) found))))
      (unless (= (length found) 1)
        (error "%d headlines have the title %S" (length found) target))
      (goto-char (car found))))
  (when at
    (let ((parts (split-string at "|"))
          (end (save-excursion (outline-next-heading) (point)))
          (case-fold-search nil))
      (unless (= (length parts) 2) (error "Not one bar in :at %S" at))
      (unless (search-forward (string-join parts) end t) (error "Not in the entry: %S" at))
      (when (save-excursion (search-forward (string-join parts) end t))
        (error "Twice in the entry: %S" at))
      (backward-char (length (cadr parts))))))

(defun orgami-oracle--finish-note (note)
  "Type NOTE in the note buffer, if there is one, and store it; cancel it when NOTE is `cancel'."
  (let ((buffer (get-buffer "*Org Note*")))
    (cond ((and buffer (null note)) (error "The command waits for a note: no :note in the case"))
          ((and note (null buffer)) (error "The command did not ask for the note %S" note))
          (buffer
           (with-current-buffer buffer
             (goto-char (point-max))
             (when (stringp note) (insert note))
             (call-interactively (key-binding (kbd (if (eq note 'cancel) "C-c C-k" "C-c C-c")))))
           (when (get-buffer "*Org Note*") (error "The note is still open"))))))

;; A question read key by key, such as the one about an open clock, takes the final C-g for a wrong
;; answer and asks again, for ever.
(advice-add 'read-char-exclusive :filter-return
            (lambda (character)
              (if (memq character '(nil ?\C-g)) (signal 'quit nil) character))
            '((name . orgami-oracle)))

(cl-defun orgami-oracle--call (command arguments &key interactive prefix input note)
  "Call COMMAND as the command loop would, then store the pending log record.
It receives ARGUMENTS, or finds them itself when INTERACTIVE, under the prefix argument PREFIX.
INPUT, in the notation of `kbd', is typed at its prompts, and NOTE in the note buffer.
Return the message of the error that ended the command, or nil."
  (let (failure)
    (setq this-command command)
    ;; A prompt reads `unread-command-events', and in batch mode does so only during a macro.  When
    ;; they run out it reads an end of file and accepts what is there, silently: hence the last key.
    (let ((unread-command-events (append (listify-key-sequence (kbd (or input ""))) (list ?\C-g)))
          (executing-kbd-macro t)
          ;; Otherwise `y-or-n-p' reads a line, which changes `this-command', and Org then does not
          ;; store the record it prepared before the question, as it does in a session.
          (noninteractive nil)
          ;; An error in a typed key would discard the rest and leave Emacs waiting for ever.
          (command-error-function
           (lambda (data &rest _)
             (message "oracle: error while typing %S: %s" input (error-message-string data))
             (kill-emacs 1)))
          (current-prefix-arg prefix))
      (condition-case signal
          (if interactive (call-interactively command) (apply command arguments))
        (error (setq failure (error-message-string signal)))
        (quit (error "The command asks for more than the :input %S" input)))
      (unless (equal unread-command-events (list ?\C-g))
        (error "The command did not read all of the :input %S" input)))
    ;; Org writes log records from `post-command-hook', which batch mode never runs.  The command
    ;; loop runs it after an error too.
    (run-hooks 'post-command-hook)
    (when org-log-setup (error "The log record was not stored"))
    (orgami-oracle--finish-note note)
    (setq last-command command)
    failure))

(defun orgami-oracle--run-step (step target)
  "Run one STEP of a case on TARGET, or on the target it names itself."
  (when (plist-get step :time) (orgami-oracle-freeze (plist-get step :time)))
  (switch-to-buffer
   (find-file-noselect (expand-file-name (or (plist-get step :file) "input.org") org-directory)))
  (orgami-oracle--go-to-target (if (plist-member step :target) (plist-get step :target) target)
                               (plist-get step :at))
  ;; As in a buffer on screen: Org aligns tags to the column displayed, in which the hidden part of
  ;; a link has no width, and what is hidden comes from fontification.
  (font-lock-ensure)
  (let ((failure (orgami-oracle--call (plist-get step :command) (plist-get step :arguments)
                                      :interactive (not (plist-member step :arguments))
                                      :prefix (plist-get step :prefix)
                                      :input (plist-get step :input)
                                      :note (plist-get step :note))))
    ;; Compared in full, so that a case shows the message of Org.
    (unless (equal failure (plist-get step :fails))
      (error "The command should end with %S, not %S" (plist-get step :fails) failure))
    (when (plist-get step :type) (insert (plist-get step :type)))))

(defun orgami-oracle--supply-ids (ids)
  "Make `org-id-new' use each of IDS in turn, and fail when none is left.
Return a function that gives those left.  The external program prints nothing, so `org-id-new'
falls back on Org's own generator, replaced here for that caller only: org-persist uses it too."
  (let (creating)
    (setq org-id-uuid-program ":")
    (advice-add 'org-id-new :around
                (lambda (new &rest arguments)
                  (setq creating t)
                  (unwind-protect (apply new arguments) (setq creating nil))))
    (advice-add 'org-id-uuid :around
                (lambda (uuid)
                  (cond ((not creating) (funcall uuid))
                        ((pop ids))
                        (t (error "No identifier left in :ids")))))
    (lambda () ids)))

(defun orgami-oracle-id-get-create-everywhere ()
  "Give an identifier to every entry, as the usual function of `before-save-hook' does (DEC-028)."
  (interactive)
  (org-map-entries #'org-id-get-create))

;; Org has no command that renames a task keyword; what matters here is how it aligns the tags.

(defun orgami-oracle-rename-keyword-everywhere (from to)
  "Write the word TO instead of the task keyword FROM on every entry, and where it is declared."
  (interactive "sKeyword: \nsNew name: ")
  (org-map-entries
   (lambda ()
     (when (equal (org-get-todo-state) from)
       (save-excursion
         (looking-at org-todo-line-regexp)
         (replace-match to t t nil 2))
       (org-align-tags))))
  (goto-char (point-min))
  (while (re-search-forward "^#\\+\\(?:\\(?:SEQ\\|TYP\\)_\\)?TODO:" nil t)
    (let ((end (copy-marker (line-end-position))))
      (while (re-search-forward (concat " \\(" (regexp-quote from) "\\)\\(?:[ (]\\|$\\)") end t)
        (replace-match to t t nil 1)))))

;; Org has no command that changes a tag in all of a file: these call `org-set-tags' with the new
;; list on every entry that has the tag itself.  The lines #+FILETAGS: and #+TAGS: are left alone.

(defun orgami-oracle-rename-tag-everywhere (from to)
  "Write the tag TO instead of FROM on every entry, once if the entry has both, or one of them twice."
  (interactive "sTag: \nsNew name: ")
  (org-map-entries
   (lambda ()
     (let ((tags (org-get-tags nil t)))
       (when (member from tags)
         (org-set-tags
          (cl-remove-duplicates
           (if (member to tags) (delete from tags) (cl-substitute to from tags :test #'equal))
           :test (lambda (one other) (and (equal one to) (equal other to)))
           :from-end t)))))))

(defun orgami-oracle-remove-tag-everywhere (tag)
  "Take TAG away from every entry."
  (interactive "sTag: ")
  (org-map-entries
   (lambda ()
     (let ((tags (org-get-tags nil t)))
       (when (member tag tags)
         (org-set-tags (delete tag tags)))))))

(defun orgami-oracle-datetree-find-today ()
  "Create the day of today in the date tree of the buffer: no command of Org does only that."
  (interactive)
  (require 'org-datetree)
  (org-datetree-find-date-create (calendar-current-date)))

(defun orgami-oracle-datetree-find-week ()
  "Create the week of today in the date tree of the buffer, without its day."
  (interactive)
  (require 'org-datetree)
  (org-datetree-find-create-entry '(year week) (calendar-current-date)))

(defun orgami-oracle-datetree-find-month ()
  "Create the month of today in the date tree of the buffer."
  (interactive)
  (require 'org-datetree)
  (org-datetree-find-month-create (calendar-current-date)))

(defun orgami-oracle-datetree-find-year ()
  "Create the year of today in the date tree of the buffer."
  (interactive)
  (require 'org-datetree)
  (org-datetree-find-create-entry '(year) (calendar-current-date)))

(defun orgami-oracle--file-bytes (file)
  "Return the bytes of FILE."
  (with-temp-buffer
    (set-buffer-multibyte nil)
    (insert-file-contents-literally file)
    (buffer-string)))

;; The files of a case are the main one, input.org, and those of its directory files/.  Commands may
;; create more.

(defconst orgami-oracle--home "/home/oracle"
  "What stands in the results for the path of the throwaway home, which is never the same.")

(defun orgami-oracle--install-files (name)
  "Copy the files of the case NAME to `org-directory', which must not exist."
  (let ((directory (expand-file-name (format "cases/%s/" name) orgami-oracle-root)))
    (if (file-directory-p (expand-file-name "files" directory))
        (copy-directory (expand-file-name "files" directory) org-directory nil t t)
      (make-directory org-directory t))
    (copy-file (expand-file-name "input.org" directory) org-directory)))

(defun orgami-oracle--files ()
  "Return the names of the files in `org-directory', relative to it."
  (mapcar (lambda (file) (file-relative-name file org-directory))
          (directory-files-recursively org-directory "")))

(defun orgami-oracle--contents ()
  "Return the alist (NAME . BYTES) of the files in `org-directory'."
  (mapcar (lambda (file)
            (cons file (orgami-oracle--file-bytes (expand-file-name file org-directory))))
          (orgami-oracle--files)))

(defun orgami-oracle--save-buffers ()
  "Save each modified buffer that visits a file of the case, as the user does in the end."
  (dolist (buffer (buffer-list))
    (with-current-buffer buffer
      (when (and buffer-file-name (buffer-modified-p))
        (unless (file-in-directory-p buffer-file-name org-directory)
          (error "A command changed a file outside the case"))
        (save-buffer)
        (when (buffer-modified-p) (error "The buffer was not saved"))))))

(defun orgami-oracle-run-case (name profile)
  "Run the case NAME under PROFILE and write the resulting files."
  (let* ((case (orgami-oracle--read-case name))
         (orgami-oracle-settings
          (mapcar (lambda (row) (or (assq (car row) orgami-oracle-operation-settings) row))
                  orgami-oracle-settings))
         (ids-left (orgami-oracle--supply-ids (plist-get case :ids)))
         (make-backup-files nil)
         before after)
    ;; Under the throwaway home, so that a path written by Org is the same on every machine.
    (setq org-directory (expand-file-name "~/oracle/"))
    (orgami-oracle--install-files name)
    (setq before (orgami-oracle--contents))
    (orgami-oracle--apply-settings profile (plist-get case :settings))
    (pcase-dolist (`(,variable ,value) (plist-get case :variables))
      (set-default-toplevel-value variable value))
    (orgami-oracle-freeze (plist-get case :time))
    (dolist (step (plist-get case :steps))
      (orgami-oracle--run-step step (plist-get case :target)))
    (when (funcall ids-left) (error "Not used: %S" (funcall ids-left)))
    ;; The result is the file that a user gets.  In Org mode, saving adds a final newline when there
    ;; is none (`require-final-newline'); a buffer that the commands left unmodified is not written.
    (orgami-oracle--save-buffers)
    (setq after (orgami-oracle--contents))
    (pcase-dolist (`(,file . ,_) before)
      (unless (assoc file after) (error "Deleted: %s" file)))
    (pcase-dolist (`(,file . ,bytes) after)
      (let ((coding-system-for-write 'no-conversion)
            (output (expand-file-name
                     (if (equal file "input.org")
                         (format "out/raw/%s/%s.org" name profile)
                       (format "out/raw/%s/%s/%s" name profile file))
                     orgami-oracle-root)))
        (make-directory (file-name-directory output) t)
        (write-region (string-replace (encode-coding-string (directory-file-name
                                                             (expand-file-name "~"))
                                                            'utf-8)
                                      orgami-oracle--home bytes)
                      nil output nil 'silent)))
    ;; A command that does nothing is more often a mistake in the case than a finding.  The key does
    ;; not require it, since a command may do nothing under one profile only.
    (when (and (not (plist-get case :unchanged)) (equal before after))
      (error "The text is unchanged; say :unchanged t if that is the finding"))))

(defun orgami-oracle-describe ()
  "Write the version record, Org's defaults, the list of runs and the profiles of the dumps."
  (when (string-match-p "mixed installation\\|can not be found" (org-version nil t))
    (error "Broken Org installation: %s" (org-version nil t)))
  (orgami-oracle--write-file
   "versions.txt"
   (concat
    "# Written by ./og oracle --update. Do not edit.\n"
    (mapconcat
     (lambda (pair) (format "%s: %s\n" (car pair) (cdr pair)))
     `(("emacs-version" . ,emacs-version)
       ("emacs-build-time" . ,(and emacs-build-time
                                   (format-time-string "%FT%TZ" emacs-build-time t)))
       ("emacs-repository-version" . ,emacs-repository-version)
       ("system-configuration" . ,system-configuration)
       ;; Without the installation path, which depends on the machine.
       ("org-version" . ,(replace-regexp-in-string " @ .*)\\'" ")" (org-version nil t))))
     "")))
  (orgami-oracle--write-file
   "org-defaults.txt"
   (concat "# Written by ./og oracle --update. Do not edit.\n"
           "# Org's default values for the variables of plan/CONFIG.md section 12.\n"
           (orgami-oracle-default-lines)))
  (orgami-oracle--write-file "syntax/vocabulary.txt" (orgami-oracle-syntax-vocabulary))
  (orgami-oracle--write-file
   "syntax-profiles.txt"
   (mapconcat (lambda (profile) (format "%s\n" profile))
              (delete-dups (mapcar #'cdr (orgami-oracle-syntax-sources)))
              ""))
  (orgami-oracle--write-file
   "runs.txt"
   (mapconcat
    (lambda (name)
      (mapconcat (lambda (profile) (format "%s %s\n" name profile))
                 (plist-get (orgami-oracle--read-case name) :profiles)
                 ""))
    (directory-files (expand-file-name "cases" orgami-oracle-root) nil "\\`[^.]")
    "")))

(defun orgami-oracle-main ()
  "Run the action named on the command line."
  (condition-case failure
      (pcase (prog1 command-line-args-left (setq command-line-args-left nil))
        ('("describe") (orgami-oracle-describe))
        (`("run" ,name ,profile) (orgami-oracle-run-case name profile))
        (`("syntax" ,profile) (orgami-oracle-syntax-run (intern profile)))
        (`("agenda" . ,names) (orgami-oracle-agenda-run-all names))
        ('("links") (orgami-oracle-links-run-all))
        ('("tasks") (orgami-oracle-tasks-run-all))
        ('("attachments") (orgami-oracle-attachments-run-all))
        ('("groups") (orgami-oracle-groups-run-all))
        ('("test")
         (require 'orgami-oracle-tests)
         (let ((stats (ert-run-tests-batch)))
           (unless (zerop (ert-stats-completed-unexpected stats))
             (kill-emacs 1))))
        (arguments (error "Unknown action: %S" arguments)))
    (error
     (message "oracle: %s" (error-message-string failure))
     (kill-emacs 1))))

(provide 'orgami-oracle)
;;; orgami-oracle.el ends here
