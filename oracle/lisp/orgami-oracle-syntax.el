;;; orgami-oracle-syntax.el --- Dump the headlines that Org sees in a file  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The syntax family of the oracle (plan/TESTING.md section 4).  The format of the dumps is described
;; in oracle/README.md.
;;
;; The fields come from the parser, `org-element': it reads the headline, the planning line and the
;; property drawer, and the agenda, `org-get-tags' and `org-map-entries' use it.  Commands that edit
;; a headline use another reader, `org-complex-heading-regexp', which `org-heading-components'
;; exposes.  The two do not always agree, so its values are added where they differ.

;;; Code:

(require 'org)
(require 'org-element)

(defun orgami-oracle-syntax--escape (text)
  "Return TEXT with backslashes, control characters and unusual or invisible spaces escaped."
  (replace-regexp-in-string
   (concat "[\\\\\u0000-\u001f\u007f-\u00a0\u1680\u2000-\u200f\u2028-\u202f"
           "\u205f-\u206f\u3000\ufeff]")
   (lambda (match) (if (equal match "\\") "\\\\" (format "\\u%04x" (string-to-char match))))
   (substring-no-properties text) t t))

(defun orgami-oracle-syntax--line (name value)
  "Return the dump line of the field NAME, or an empty string when VALUE is nil."
  (cond ((null value) "")
        ((equal value "") (concat name ":\n"))
        (t (concat name ": " (orgami-oracle-syntax--escape value) "\n"))))

(defun orgami-oracle-syntax--priority (value)
  "Return the priority VALUE, an integer or nil, as it is written in a cookie."
  (cond ((null value) nil)
        ;; Numbers go up to 64, the code of the character before A.
        ((> value 64) (string value))
        (t (number-to-string value))))

(defun orgami-oracle-syntax--components (position fields)
  "Return the lines of `org-heading-components' at POSITION that differ from FIELDS.
FIELDS is the list of level, keyword, priority, title and tags given by the parser, as strings."
  (pcase-let ((`(,level ,_ ,keyword ,priority ,title ,tags)
               (save-excursion (goto-char position) (org-heading-components))))
    (cl-mapcar
     (lambda (name parsed component)
       (if (equal (or parsed "") (or component ""))
           ""
         (orgami-oracle-syntax--line (concat "components-" name) (or component ""))))
     '("level" "keyword" "priority" "title" "tags")
     fields
     (list (and level (number-to-string level))
           keyword (orgami-oracle-syntax--priority priority) title tags))))

(defun orgami-oracle-syntax--headline (headline)
  "Return the block of lines of HEADLINE."
  (let* ((level (number-to-string (org-element-property :true-level headline)))
         (keyword (org-element-property :todo-keyword headline))
         (priority (orgami-oracle-syntax--priority (org-element-property :priority headline)))
         (title (org-element-property :raw-value headline))
         (tags (org-element-property :tags headline))
         (tags (and tags (org-make-tag-string tags)))
         (stamp (lambda (property)
                  (org-element-property :raw-value (org-element-property property headline))))
         (drawer (org-element-map
                     (seq-filter (lambda (child) (org-element-type-p child 'section))
                                 (org-element-contents headline))
                     'property-drawer #'identity nil t)))
    (apply
     #'concat
     "\n"
     (orgami-oracle-syntax--line "headline" level)
     (orgami-oracle-syntax--line
      "line" (number-to-string (line-number-at-pos (org-element-begin headline) t)))
     (orgami-oracle-syntax--line "keyword" keyword)
     (orgami-oracle-syntax--line "priority" priority)
     (orgami-oracle-syntax--line "comment" (and (org-element-property :commentedp headline) "yes"))
     (orgami-oracle-syntax--line "title" title)
     (orgami-oracle-syntax--line "tags" tags)
     (orgami-oracle-syntax--line "CLOSED" (funcall stamp :closed))
     (orgami-oracle-syntax--line "DEADLINE" (funcall stamp :deadline))
     (orgami-oracle-syntax--line "SCHEDULED" (funcall stamp :scheduled))
     (orgami-oracle-syntax--line
      "properties"
      (and drawer
           ;; As written: the properties of the headline itself have upper-case names.
           (string-join (org-element-map drawer 'node-property
                          (lambda (property) (org-element-property :key property)))
                        " ")))
     (orgami-oracle-syntax--components (org-element-begin headline)
                                       (list level keyword priority title tags)))))

(defun orgami-oracle-syntax--element (element)
  "Return the line of ELEMENT: its type, its first and its last line, blank lines excluded."
  (orgami-oracle-syntax--line
   "element"
   (format "%s %d-%d"
           (org-element-type element)
           (line-number-at-pos (org-element-begin element) t)
           (save-excursion
             (goto-char (org-element-end element))
             (skip-chars-backward " \t\r\n" (org-element-begin element))
             (line-number-at-pos nil t)))))

(defun orgami-oracle-syntax-dump (source profile elements)
  "Return the dump of the current buffer, which holds SOURCE read under PROFILE.
With ELEMENTS, add the types and lines of the elements."
  (org-with-wide-buffer
   ;; The parser reads priorities and planning lines under the value of the caller, which is t by
   ;; default.  They are defined with capitals and its other readers bind nil, so nil is used here.
   (let (case-fold-search)
     (concat
      "# Written by ./og oracle --update. Do not edit.\n"
      (orgami-oracle-syntax--line "source" source)
      (orgami-oracle-syntax--line "profile" (symbol-name profile))
      (orgami-oracle-syntax--line "active" (string-join org-not-done-keywords " "))
      (orgami-oracle-syntax--line "done" (string-join org-done-keywords " "))
      (apply #'concat
             (org-element-map (org-element-parse-buffer 'element) org-element-all-elements
               (lambda (element)
                 (cond ((org-element-type-p element 'headline)
                        (orgami-oracle-syntax--headline element))
                       ((or (not elements) (org-element-type-p element '(section node-property)))
                        nil)
                       (t (orgami-oracle-syntax--element element))))))))))

(defun orgami-oracle-syntax-sources ()
  "Return the alist (SOURCE . PROFILE) of the files to dump, in alphabetical order."
  (let* ((root (expand-file-name "syntax/" orgami-oracle-root))
         (sources (mapcar (lambda (file) (file-relative-name file root))
                          (directory-files-recursively root "\\.org\\'")))
         (declared
          (mapcar (lambda (line)
                    (unless (string-match "\\`\\(.+\\) \\([a-z-]+\\)\\'" line)
                      (error "syntax/profiles.txt: not a source and a profile: %s" line))
                    (cons (match-string 1 line) (intern (match-string 2 line))))
                  (seq-remove (lambda (line) (string-prefix-p "#" line))
                              (split-string (orgami-oracle--read-file "syntax/profiles.txt")
                                            "\n" t)))))
    (pcase-dolist (`(,source . ,profile) declared)
      (unless (member source sources)
        (error "syntax/profiles.txt: no such source: %s" source))
      (unless (file-exists-p (expand-file-name (format "profiles/%s.toml" profile)
                                               orgami-oracle-root))
        (error "syntax/profiles.txt: unknown profile: %s" profile)))
    (mapcar (lambda (source) (cons source (alist-get source declared 'org-defaults nil #'equal)))
            (sort sources #'string<))))

(defun orgami-oracle-syntax-run (profile)
  "Write the dump of every source read under PROFILE."
  (orgami-oracle--apply-settings profile nil)
  (pcase-dolist (`(,source . ,declared) (orgami-oracle-syntax-sources))
    (when (eq declared profile)
      ;; Visited like any file, so that Emacs detects the byte order mark and the line endings.
      (with-current-buffer (find-file-noselect
                            (expand-file-name (concat "syntax/" source) orgami-oracle-root))
        (orgami-oracle--write-file
         (format "syntax/%s.headlines" source)
         ;; Fixtures may stand for a real file: their dumps say nothing about the text.
         (orgami-oracle-syntax-dump source profile (not (string-prefix-p "fixtures/" source))))
        (kill-buffer)))))

(provide 'orgami-oracle-syntax)
;;; orgami-oracle-syntax.el ends here
