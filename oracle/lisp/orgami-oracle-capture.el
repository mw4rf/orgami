;;; orgami-oracle-capture.el --- Capture and refile in the oracle  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The settings of plan/CONFIG.md sections 8 and 9 that only the operations family needs, as rows of
;; the table of `orgami-oracle-settings', and the commands that cases call because the command of
;; Org takes a position in a buffer.  The correspondence is described in oracle/README.md.

;;; Code:

(require 'org)
(require 'org-capture)
(require 'org-refile)
(require 'orgami-oracle-settings)

(defconst orgami-oracle-operation-settings
  '((org-capture-templates orgami-oracle-capture--templates "capture.template" "capture.position")
    (org-refile-targets orgami-oracle-capture--refile-targets "refile.targets"))
  "Rows that replace those of `orgami-oracle-settings' for the operations; same format.
The agenda family does not use them.")

(defconst orgami-oracle-capture--template-keys
  '("name" "key" "target" "keyword" "tags" "scheduled" "deadline" "properties" "body" "position")
  "Keys of a capture template in plan/CONFIG.md section 8.")

(defun orgami-oracle-capture--check-keys (table known)
  "Fail when TABLE has a key that is not in KNOWN."
  (maphash (lambda (key _) (unless (member key known) (error "Unknown key %S" key))) table))

(defun orgami-oracle-capture--templates (templates position)
  "Convert the `capture.template' tables TEMPLATES, with POSITION as default position.
A template that no template of Org can express is left out: org-capture then does not know its key."
  (delq nil (mapcar (lambda (template)
                      (orgami-oracle-capture--template template (or position "first-child")))
                    templates)))

(defun orgami-oracle-capture--template (template default-position)
  "Convert one TEMPLATE, or return nil when Org has no equivalent; see DEFAULT-POSITION."
  (orgami-oracle-capture--check-keys template orgami-oracle-capture--template-keys)
  (let ((position (gethash "position" template default-position))
        (target (orgami-oracle-capture--target (gethash "target" template))))
    (unless (member position '("first-child" "last-child" "by-date-desc" "ask"))
      (error "Unknown position: %S" position))
    (and target
         (member position '("first-child" "last-child"))
         `(,(orgami-oracle--string (gethash "key" template))
           ,(orgami-oracle--string (gethash "name" template))
           entry ,target ,(orgami-oracle-capture--text template)
           ;; Stored at once, as when the user changes nothing in the capture buffer.
           :immediate-finish t
           :before-finalize orgami-oracle-capture--restore-percents
           ,@(and (equal position "first-child") '(:prepend t))))))

(defun orgami-oracle-capture--target (target)
  "Convert TARGET, or return nil when the user is asked for it."
  (orgami-oracle-capture--check-keys target '("file" "outline" "datetree" "selected" "ask"))
  (let ((file (gethash "file" target))
        (tree (gethash "datetree" target))
        (outline (orgami-oracle--string-list (gethash "outline" target []))))
    (cond (tree `(file+olp+datetree ,tree ,@outline))
          ((and file outline) `(file+olp ,file ,@outline))
          (file `(file ,file))
          ((gethash "selected" target) '(function org-back-to-heading))
          ((gethash "ask" target) nil)
          (t (error "Unknown target")))))

(defconst orgami-oracle-capture--percent "\uE000"
  "What stands for a literal percent sign in a template until the entry is stored.
Org has no escape for one that no placeholder follows, nor for \"%?\".")

(defun orgami-oracle-capture--restore-percents ()
  "Put the percent signs of the preferences in the target buffer."
  (save-excursion
    (goto-char (point-min))
    (while (search-forward orgami-oracle-capture--percent nil t)
      (replace-match "%" t t))))

(defun orgami-oracle-capture--text (template)
  "Return the text of TEMPLATE in the notation of `org-capture-templates'.
Org asks for the title, and for the dates that the template asks for."
  (let ((literal (lambda (text) (string-replace "%" orgami-oracle-capture--percent text)))
        (keyword (gethash "keyword" template ""))
        (tags (orgami-oracle--string-list (gethash "tags" template [])))
        (properties (gethash "properties" template))
        (body (gethash "body" template ""))
        planning)
    (pcase-dolist (`(,name . ,word) '(("scheduled" . "SCHEDULED") ("deadline" . "DEADLINE")))
      (pcase (gethash name template "none")
        ("none")
        ("today" (push (concat word ": %t") planning))
        ("ask" (push (format "%s: %%^{%s}t" word word) planning))
        (other (error "Unknown date: %S" other))))
    (concat "* " (if (equal keyword "") "" (concat keyword " ")) "%^{Title}"
            (and tags (format " :%s:" (string-join tags ":")))
            "\n"
            ;; The last one set is the first on the line, as with org-schedule then org-deadline.
            (and planning (concat (string-join planning " ") "\n"))
            (and properties
                 (> (hash-table-count properties) 0)
                 (let (lines)
                   (maphash (lambda (key value)
                              (push (format org-property-format (concat ":" key ":")
                                            (funcall literal value))
                                    lines))
                            properties)
                   (format ":PROPERTIES:\n%s\n:END:\n" (string-join (nreverse lines) "\n"))))
            (funcall literal body))))

(defun orgami-oracle-capture--refile-targets (targets)
  "Convert TARGETS, the value of `refile.targets'."
  (mapcar (lambda (target)
            (orgami-oracle-capture--check-keys target '("scope" "max_level"))
            (unless (equal (gethash "scope" target) "workspace") (error "Unknown scope"))
            `(orgami-oracle-capture-workspace-files
              :maxlevel . ,(orgami-oracle--integer (gethash "max_level" target))))
          targets))

(defun orgami-oracle-capture-workspace-files ()
  "Return the Org files of the case, by name."
  (directory-files-recursively (expand-file-name org-directory) "\\.org\\'"))

;;; Commands for cases

(defun orgami-oracle-refile (file &rest outline)
  "Call `org-refile' on the entry at point, to the heading OUTLINE of FILE.
FILE is relative to `org-directory'.  Without OUTLINE the target is the top level of the file.
`org-refile' takes the target as a position in a buffer, which a case cannot hold."
  (interactive (list (read-string "File: ")))
  (let ((path (expand-file-name file org-directory)))
    (org-refile nil nil
                (list (or (car (last outline)) file)
                      path
                      nil
                      (and outline (marker-position (org-find-olp (cons path outline))))))))

(provide 'orgami-oracle-capture)
;;; orgami-oracle-capture.el ends here
