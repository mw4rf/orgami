;;; orgami-oracle-groups.el --- Dump what a search for a group of tags finds  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The groups family of the oracle (plan/TESTING.md section 4).  The format of the dumps and of the
;; runs, which are declared in cases/groups/runs.el, is described in oracle/README.md.

;;; Code:

(require 'org)
(require 'org-agenda)
(require 'orgami-oracle-settings)
(require 'orgami-oracle-syntax)
(require 'orgami-oracle-tasks)

(declare-function orgami-oracle--apply-settings "orgami-oracle" (profile extra))
(declare-function orgami-oracle--read-file "orgami-oracle" (name))
(declare-function orgami-oracle--write-file "orgami-oracle" (name text))
(declare-function orgami-oracle-freeze "orgami-oracle" (time))
(defvar orgami-oracle-root)

;;; Settings

(defconst orgami-oracle-groups-settings
  '((org-tag-persistent-alist orgami-oracle-groups--persistent "tags.persistent" "tags.group"))
  "Rows that replace those of `orgami-oracle-settings' for this family; same format.")

(defun orgami-oracle-groups--persistent (persistent groups)
  "Return `org-tag-persistent-alist' for the tags PERSISTENT and the tables GROUPS."
  (append
   (mapcar #'list (and persistent (orgami-oracle--string-list persistent)))
   (mapcan (lambda (group)
             (let ((exclusive (orgami-oracle--boolean (gethash "exclusive" group t)))
                   (parent (gethash "parent" group)))
               (append (list (list (if exclusive :startgroup :startgrouptag)))
                       (and parent (list (list parent) (list :grouptags)))
                       (mapcar #'list (orgami-oracle--string-list (gethash "tags" group)))
                       (list (list (if exclusive :endgroup :endgrouptag))))))
           (append groups nil))))

;;; Dumps

(defun orgami-oracle-groups--files (run)
  "Return the pairs of a name and a path of the sources of RUN."
  (mapcar (lambda (source)
            (cons source (expand-file-name (concat "groups/" source) orgami-oracle-root)))
          (plist-get run :sources)))

(defun orgami-oracle-groups--tags (files)
  "Return every tag that the entries of FILES have or that is offered there, sorted."
  (let (tags)
    (dolist (file files)
      (with-current-buffer (find-file-noselect (cdr file))
        (pcase-dolist (`(,tag . ,_) org-current-tag-alist)
          (when (stringp tag) (push tag tags)))
        (org-map-entries
         (lambda () (setq tags (append (mapcar #'substring-no-properties (org-get-tags)) tags))))))
    (sort (seq-uniq tags) #'string<)))

(defun orgami-oracle-groups--group-lines (files)
  "Return one line for each group that Org reads in each of FILES."
  (mapconcat
   (lambda (file)
     (mapconcat (lambda (group)
                  (orgami-oracle-syntax--line "group" (format "%s %S" (car file) group)))
                (buffer-local-value 'org-tag-groups-alist (find-file-noselect (cdr file))) ""))
   files ""))

(defun orgami-oracle-groups--found (tag files)
  "Return the lines on what the search for TAG finds in the agenda of FILES."
  (concat
   "\n"
   (orgami-oracle-syntax--line "tag" tag)
   (condition-case failure
       (orgami-oracle-syntax--line
        "finds"
        (mapconcat
         (lambda (item)
           (format "%s:%d" (car (rassoc (car item) files)) (cdr item)))
         (orgami-oracle-groups--listed (concat "+" tag) files) " "))
     (error (orgami-oracle-syntax--line "fails" (error-message-string failure))))))

(defun orgami-oracle-groups--listed (match files)
  "Return the path and the line of each headline that MATCH selects in the agenda of FILES."
  (let ((org-agenda-files (mapcar #'cdr files))
        (org-agenda-window-setup 'current-window)
        (org-agenda-sorting-strategy '(category-keep))
        items)
    (org-tags-view nil match)
    (with-current-buffer org-agenda-buffer-name
      (goto-char (point-min))
      (while (not (eobp))
        (when-let* ((marker (get-text-property (point) 'org-hd-marker)))
          (push (with-current-buffer (marker-buffer marker)
                  (cons buffer-file-name (org-with-wide-buffer (line-number-at-pos marker t))))
                items))
        (forward-line 1))
      (let ((inhibit-read-only t)) (kill-buffer)))
    (nreverse items)))

;;; Runs

(defun orgami-oracle-groups--run (run)
  "Write the dump of RUN."
  (cl-loop for (key) on run by #'cddr
           unless (memq key '(:name :sources :settings)) do (error "Unknown key %s" key))
  (orgami-oracle--apply-settings 'org-defaults (plist-get run :settings))
  (orgami-oracle-freeze "2024-02-29 14:05")
  (let ((files (orgami-oracle-groups--files run)))
    (with-current-buffer (find-file-noselect (cdar files))
      (orgami-oracle--write-file
       (concat "groups/" (plist-get run :name) ".matches")
       (concat
        "# Written by ./og oracle --update. Do not edit.\n"
        (mapconcat (lambda (file) (orgami-oracle-syntax--line "source" (car file))) files "")
        (orgami-oracle-tasks--setting-lines)
        (orgami-oracle-groups--group-lines files)
        (save-current-buffer
          (mapconcat (lambda (tag) (orgami-oracle-groups--found tag files))
                     (orgami-oracle-groups--tags files) "")))))
    (pcase-dolist (`(,_ . ,path) files)
      (kill-buffer (find-buffer-visiting path)))))

(defun orgami-oracle-groups-run-all ()
  "Write the dump of every run of groups/runs.el."
  (let* ((orgami-oracle-settings
          (mapcar (lambda (row) (or (assq (car row) orgami-oracle-groups-settings) row))
                  orgami-oracle-settings))
         (runs (car (read-from-string (orgami-oracle--read-file "groups/runs.el"))))
         (names (mapcar (lambda (run) (plist-get run :name)) runs))
         ;; Each run starts from the values Org has when it is loaded.
         (initial (cl-loop for (variable) in orgami-oracle-settings
                           when (boundp variable)
                           collect (cons variable (default-value variable)))))
    (unless (equal names (seq-uniq names)) (error "groups/runs.el: two runs write the same dump"))
    (dolist (run runs)
      (pcase-dolist (`(,variable . ,value) initial)
        (set-default variable value))
      (condition-case failure
          (orgami-oracle-groups--run run)
        (error (error "groups/%s: %s" (plist-get run :name) (error-message-string failure)))))))

(provide 'orgami-oracle-groups)
;;; orgami-oracle-groups.el ends here
