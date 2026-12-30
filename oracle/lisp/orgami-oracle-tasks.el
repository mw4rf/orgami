;;; orgami-oracle-tasks.el --- Dump the stuck projects and the blocked tasks  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The tasks family of the oracle (plan/TESTING.md section 4).  The format of the dumps and of the
;; runs, which are declared in cases/tasks/runs.el, is described in oracle/README.md.

;;; Code:

(require 'org)
(require 'org-agenda)
(require 'orgami-oracle-agenda)
(require 'orgami-oracle-settings)
(require 'orgami-oracle-syntax)

(declare-function orgami-oracle--apply-settings "orgami-oracle" (profile extra))
(declare-function orgami-oracle--read-file "orgami-oracle" (name))
(declare-function orgami-oracle--write-file "orgami-oracle" (name text))
(declare-function orgami-oracle-freeze "orgami-oracle" (time))
(defvar orgami-oracle-root)

;;; Settings

(defconst orgami-oracle-tasks-settings
  '((org-stuck-projects orgami-oracle-tasks--projects "projects.match" "projects.next_keywords"
                        "projects.next_tags" "projects.next_text")
    (org-agenda-dim-blocked-tasks orgami-oracle-tasks--dim "agenda.dim_blocked")
    (org-use-property-inheritance orgami-oracle-agenda--inherited-properties "property"))
  "Rows that replace those of `orgami-oracle-settings' for this family; same format.")

(defconst orgami-oracle-tasks-matchers
  '(("level:2 not todo:DONE" . "+LEVEL=2/-DONE")
    ("level:<=2 todo:active" . "+LEVEL<=2/!")
    ("tag:project" . "+project")
    ("todo:PROJECT" . "/PROJECT"))
  "The queries of orgami that the runs use, with the matcher of Org that says the same.")

(defun orgami-oracle-tasks--projects (match keywords tags text)
  "Return `org-stuck-projects' for the preferences MATCH, KEYWORDS, TAGS and TEXT."
  (let ((standard (eval (car (get 'org-stuck-projects 'standard-value)) t)))
    (list (if match
              (or (cdr (assoc match orgami-oracle-tasks-matchers))
                  (error "No matcher for %S; see `orgami-oracle-tasks-matchers'" match))
            (nth 0 standard))
          (if keywords (orgami-oracle--string-list keywords) (nth 1 standard))
          (if tags (orgami-oracle--string-list tags) (nth 2 standard))
          (if text (regexp-quote (orgami-oracle--string text)) (nth 3 standard)))))

(defun orgami-oracle-tasks--dim (value)
  "Convert VALUE, a boolean or \"hide\"."
  (if (equal value "hide") 'invisible (orgami-oracle--boolean value)))

;;; Dumps

(defun orgami-oracle-tasks--listed (file command)
  "Return what the agenda made by COMMAND lists of FILE, in order.
Each item is the line of the headline and the value of `org-todo-blocked'."
  (let ((org-agenda-files (list file))
        (org-agenda-window-setup 'current-window)
        items)
    (funcall command)
    (with-current-buffer org-agenda-buffer-name
      (goto-char (point-min))
      (while (not (eobp))
        (when-let* ((marker (get-text-property (point) 'org-hd-marker)))
          (push (list (with-current-buffer (marker-buffer marker)
                        (org-with-wide-buffer (line-number-at-pos marker t)))
                      (get-text-property (point) 'org-todo-blocked))
                items))
        (forward-line 1))
      (let ((inhibit-read-only t)) (kill-buffer)))
    (nreverse items)))

(defun orgami-oracle-tasks-stuck (file)
  "Return the lines of the stuck projects of FILE."
  (condition-case failure
      (mapconcat (lambda (item) (format "entry: %d\n" (car item)))
                 (orgami-oracle-tasks--listed file #'org-agenda-list-stuck-projects) "")
    (error (orgami-oracle-syntax--line "fails" (error-message-string failure)))))

(defun orgami-oracle-tasks--refusal (text line)
  "Return why Org refuses to complete the entry at LINE of TEXT: `entry', `checkbox' or nil."
  (with-temp-buffer
    (insert text)
    (org-mode)
    (goto-char (point-min))
    (forward-line (1- line))
    (let ((show-message (symbol-function 'message))
          refusal)
      (cl-letf (((symbol-function 'message)
                 (lambda (format &rest arguments)
                   (let ((said (and format (apply #'format-message format arguments))))
                     (when (and said (string-match "TODO state change .* blocked (by \\(.\\)" said))
                       (setq refusal (if (equal (match-string 1 said) "\"") 'entry 'checkbox))))
                   (apply show-message format arguments))))
        (org-todo 'done))
      ;; The message says what happened.
      (goto-char (point-min))
      (forward-line (1- line))
      (unless (eq (null refusal) (and (org-entry-is-done-p) t))
        (error "Line %d: the message and the state do not agree" line))
      refusal)))

(defun orgami-oracle-tasks-blocked (file)
  "Return one block of lines for each entry of FILE: what `org-todo' and the agenda do with it."
  (let ((listed (orgami-oracle-tasks--listed file (lambda () (org-todo-list))))
        (text (with-current-buffer (find-file-noselect file) (buffer-string)))
        blocks)
    (with-current-buffer (find-file-noselect file)
      (org-with-wide-buffer
       (goto-char (point-min))
       (while (re-search-forward org-outline-regexp-bol nil t)
         (forward-line 0)
         (let* ((line (line-number-at-pos nil t))
                (refusal (orgami-oracle-tasks--refusal text line))
                (item (assq line listed)))
           (push (concat "\n"
                         (orgami-oracle-syntax--line "entry" (number-to-string line))
                         (orgami-oracle-syntax--line "refused" (and refusal (symbol-name refusal)))
                         (orgami-oracle-syntax--line "blocked" (and (org-entry-blocked-p) "yes"))
                         (orgami-oracle-syntax--line
                          "listed" (and item (pcase (nth 1 item)
                                               ('nil "plain") ('invisible "hidden") (_ "dimmed")))))
                 blocks))
         (end-of-line))))
    (apply #'concat (nreverse blocks))))

;;; Runs

(defun orgami-oracle-tasks--dump-name (run)
  "Return the name of the dump of RUN."
  (concat (plist-get run :source)
          (and (plist-get run :name) (concat "." (plist-get run :name)))
          (format ".%s" (plist-get run :dump))))

(defun orgami-oracle-tasks--setting-lines ()
  "Return one line for each setting whose value in this buffer is not Org's default."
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

(defun orgami-oracle-tasks--run (run)
  "Write the dump of RUN."
  (cl-loop for (key) on run by #'cddr
           unless (memq key '(:source :name :dump :settings)) do (error "Unknown key %s" key))
  (let ((file (expand-file-name (concat "tasks/" (plist-get run :source)) orgami-oracle-root))
        buffer)
    (orgami-oracle--apply-settings 'org-defaults (plist-get run :settings))
    (orgami-oracle-freeze "2024-02-29 14:05")
    (setq buffer (find-file-noselect file))
    (with-current-buffer buffer
      (let ((before (buffer-string)))
        (orgami-oracle--write-file
         (concat "tasks/" (orgami-oracle-tasks--dump-name run))
         (concat
          "# Written by ./og oracle --update. Do not edit.\n"
          (orgami-oracle-syntax--line "source" (plist-get run :source))
          (orgami-oracle-tasks--setting-lines)
          (pcase (plist-get run :dump)
            ;; An agenda leaves another buffer current.
            ('stuck (concat "\n" (save-current-buffer (orgami-oracle-tasks-stuck file))))
            ('blocked (save-current-buffer (orgami-oracle-tasks-blocked file)))
            (other (error "Unknown dump %S" other)))))
        (unless (equal before (buffer-string)) (error "The file was changed"))))
    (kill-buffer buffer)))

(defun orgami-oracle-tasks-run-all ()
  "Write the dump of every run of tasks/runs.el."
  (let* ((orgami-oracle-settings
          (mapcar (lambda (row) (or (assq (car row) orgami-oracle-tasks-settings) row))
                  orgami-oracle-settings))
         (runs (car (read-from-string (orgami-oracle--read-file "tasks/runs.el"))))
         (names (mapcar #'orgami-oracle-tasks--dump-name runs))
         ;; Each run starts from the values Org has when it is loaded.
         (initial (cl-loop for (variable) in orgami-oracle-settings
                           when (boundp variable)
                           collect (cons variable (default-value variable)))))
    (unless (equal names (seq-uniq names)) (error "tasks/runs.el: two runs write the same dump"))
    (dolist (run runs)
      (pcase-dolist (`(,variable . ,value) initial)
        (set-default variable value))
      (condition-case failure
          (orgami-oracle-tasks--run run)
        (error (error "tasks/%s: %s" (orgami-oracle-tasks--dump-name run)
                      (error-message-string failure)))))))

(provide 'orgami-oracle-tasks)
;;; orgami-oracle-tasks.el ends here
