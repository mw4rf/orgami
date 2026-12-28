;;; orgami-oracle.el --- Run Org commands on cases and record the result  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; Started by oracle/run.sh, never by hand, in a temporary directory that holds copies of what it
;; needs: lisp/, profiles/, cases/, syntax/, agenda/ and out/.  It never knows the path of the repository.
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

(defun orgami-oracle--read-case (name)
  "Return the property list of the case NAME.  It is read as data, never evaluated."
  (let* ((text (orgami-oracle--read-file (format "cases/%s/case.el" name)))
         (form (read-from-string text))
         (case (car form))
         (known '(:time :target :command :arguments :settings :profiles)))
    (unless (string-match-p "\\`\\(?:[ \t\n]\\|;.*\n\\)*\\'" (substring text (cdr form)))
      (error "%s: text after the property list" name))
    (unless (plistp case) (error "%s: not a property list" name))
    (cl-loop for (key) on case by #'cddr
             unless (memq key known) do (error "%s: unknown key %s" name key))
    (cl-flet ((check (key valid)
                (unless (funcall valid (plist-get case key))
                  (error "%s: missing or invalid %s" name key))))
      (check :time #'stringp)
      (check :target #'stringp)
      (check :command #'commandp)
      (check :arguments #'listp)
      (check :settings #'string-or-null-p)
      (check :profiles (lambda (profiles) (and (consp profiles) (seq-every-p #'symbolp profiles)))))
    (dolist (profile (plist-get case :profiles))
      (unless (file-exists-p (expand-file-name (format "profiles/%s.toml" profile)
                                               orgami-oracle-root))
        (error "%s: unknown profile %s" name profile)))
    case))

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

(defun orgami-oracle--go-to-target (target)
  "Move to the only headline whose title is TARGET."
  (let (found)
    (org-map-entries (lambda ()
                       (when (equal (org-get-heading t t t t) target)
                         (push (point) found))))
    (unless (= (length found) 1)
      (error "%d headlines have the title %S" (length found) target))
    (goto-char (car found))))

(defun orgami-oracle--call (command arguments)
  "Call COMMAND with ARGUMENTS as the command loop would, then store the pending log record."
  (setq this-command command)
  (apply command arguments)
  ;; Org writes log records from `post-command-hook', which batch mode never runs.
  (run-hooks 'post-command-hook)
  (when (get-buffer "*Org Note*")
    (error "The command waits for a note: not supported yet")))

(defun orgami-oracle-run-case (name profile)
  "Run the case NAME under PROFILE and write the resulting text."
  (let ((case (orgami-oracle--read-case name))
        (input (expand-file-name "~/oracle/input.org")))
    ;; Under the throwaway home, so that a path written by Org is the same on every machine.
    (make-directory (file-name-directory input) t)
    (copy-file (expand-file-name (format "cases/%s/input.org" name) orgami-oracle-root) input)
    (orgami-oracle--apply-settings profile (plist-get case :settings))
    (orgami-oracle-freeze (plist-get case :time))
    (switch-to-buffer (find-file-noselect input))
    (orgami-oracle--go-to-target (plist-get case :target))
    (orgami-oracle--call (plist-get case :command) (plist-get case :arguments))
    ;; Not `save-buffer', whose hooks and `require-final-newline' would add their own changes.
    (let ((output (expand-file-name (format "out/raw/%s/%s.org" name profile) orgami-oracle-root))
          (coding-system-for-write buffer-file-coding-system))
      (make-directory (file-name-directory output) t)
      (org-with-wide-buffer (write-region (point-min) (point-max) output nil 'silent)))))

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
