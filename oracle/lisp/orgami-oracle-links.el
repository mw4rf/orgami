;;; orgami-oracle-links.el --- Dump where links lead  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The links family of the oracle (plan/TESTING.md section 4).  Each directory of cases/links/ is a
;; workspace; its dump says where `org-open-at-point' goes from each link of its files.  The format
;; is described in oracle/README.md.
;;
;; Nothing leaves Emacs: a link of another type than those of Org files is only named, and a file
;; that Org would give to a program of the system, or that is outside the home directory, is not
;; opened.

;;; Code:

(require 'org)
(require 'org-element)
(require 'org-id)
(require 'orgami-oracle-syntax)

(declare-function orgami-oracle--apply-settings "orgami-oracle" (profile extra))
(declare-function orgami-oracle--write-file "orgami-oracle" (name text))
(defvar orgami-oracle-root)

(defconst orgami-oracle-links--followed '("coderef" "custom-id" "file" "fuzzy" "id" "radio")
  "The types of links that lead into an Org file, in lower case.  No other one is opened.")

;;; Before each link

(defun orgami-oracle-links--kill-buffers (directory)
  "Kill the buffers that visit something in DIRECTORY."
  (dolist (buffer (buffer-list))
    (with-current-buffer buffer
      (when (file-in-directory-p (or buffer-file-name default-directory) directory)
        (when (and buffer-file-name (buffer-modified-p)) (error "A link changed a file"))
        (kill-buffer buffer)))))

(defun orgami-oracle-links--read-ids (files)
  "Make a new table of the identifiers of FILES, which are read in this order."
  (setq org-id-locations nil
        org-id-files nil
        org-id--locations-checksum nil)
  (when (file-exists-p org-id-locations-file) (delete-file org-id-locations-file))
  (org-id-update-id-locations files t))

;;; Where point is

(defun orgami-oracle-links--at ()
  "Return what is at point, as `headline Title', `target name', `name name', `start' or `text'."
  (let ((case-fold-search t)
        (context (org-element-context)))
    (cond ((and (bolp) (org-at-heading-p)) (concat "headline " (org-get-heading t t t t)))
          ((and (org-element-type-p context 'target) (= (point) (org-element-begin context)))
           (concat "target " (org-element-property :value context)))
          ((looking-at "[ \t]*#\\+NAME:[ \t]*\\(.*?\\)[ \t]*$")
           (concat "name " (match-string-no-properties 1)))
          ((bobp) "start")
          (t "text"))))

(defun orgami-oracle-links--destination (directory origin position matches)
  "Return the value of the field `opens' for the current buffer and point.
Files are named from DIRECTORY.  The link is at POSITION of the buffer ORIGIN.  MATCHES is the
number of matches of a regular expression that Org showed, or nil."
  (if (derived-mode-p 'dired-mode)
      (concat (file-relative-name default-directory directory) " directory")
    (concat
     (file-relative-name buffer-file-name directory)
     (cond (matches (format " occur %d" matches))
           ((not (file-exists-p buffer-file-name)) " new-file")
           ;; Visiting the file that holds the link does not move point.
           ((and (eq (current-buffer) origin) (= (point) position)) " unmoved")
           (t (format " %s %s" (orgami-oracle-syntax--place (point))
                      (orgami-oracle-links--at)))))))

;;; One link

(defun orgami-oracle-links--open (directory position)
  "Open the link at POSITION of the current buffer and return the lines that say what happened.
Files are named from DIRECTORY."
  (let ((origin (current-buffer))
        (home (file-truename "~/"))
        (occur (symbol-function 'org-occur))
        (open-file (symbol-function 'org-open-file))
        asked matches)
    (switch-to-buffer origin)
    (goto-char position)
    (let ((result
           (catch 'orgami-oracle-links
             (cl-letf (((symbol-function 'start-process-shell-command)
                        (lambda (&rest _) (throw 'orgami-oracle-links "system: yes\n")))
                       ;; Elsewhere in an entry, Org lists the links of the entry to choose from.
                       ((symbol-function 'org-offer-links-in-entry)
                        (lambda (&rest _) (throw 'orgami-oracle-links "offers: entry\n")))
                       ((symbol-function 'browse-url)
                        (lambda (&rest _) (error "A link would leave Emacs")))
                       ((symbol-function 'org-open-file)
                        (lambda (path &rest arguments)
                          (unless (string-prefix-p home (file-truename (expand-file-name path)))
                            (error "A link leaves the home directory"))
                          (apply open-file path arguments)))
                       ((symbol-function 'org-occur)
                        (lambda (&rest arguments) (setq matches (apply occur arguments))))
                       ;; The only question is whether to create a heading.
                       ((symbol-function 'yes-or-no-p)
                        (lambda (prompt)
                          (unless (string-match-p "create this as a new heading" prompt)
                            (error "Unexpected question: %s" prompt))
                          (setq asked t)
                          nil)))
               (condition-case failure
                   (progn (org-open-at-point) nil)
                 (error (orgami-oracle-syntax--line
                         "fails" (string-replace (abbreviate-file-name directory) ""
                                                 (string-replace directory ""
                                                                 (error-message-string failure))))))))))
      (concat
       (and asked "asks: create\n")
       (or result
           (orgami-oracle-syntax--line
            "opens" (orgami-oracle-links--destination directory origin position matches)))))))

(defun orgami-oracle-links--of-file (file)
  "Return the place and the description of each link of FILE, in text order."
  (with-current-buffer (find-file-noselect file)
    (org-element-map (org-element-parse-buffer) 'link
      (lambda (link)
        (list (org-element-begin link)
              (org-element-property :type link)
              (concat (orgami-oracle-syntax--place (org-element-begin link))
                      (orgami-oracle-syntax--link link)))))))

(defun orgami-oracle-links--without-text (lines files directory)
  "Return LINES, those of `orgami-oracle-links--open', without the text of the workspace.
A file that is not one of FILES, which are in DIRECTORY, is called `another'."
  (let ((case-fold-search nil))
    (cond
     ((string-match "^fails: \\([^:\"]*[^:\" ]\\)" lines)
      (concat (substring lines 0 (match-end 0)) "\n"))
     ((string-match (concat "^opens: \\(.*?\\)\\( directory\\| new-file\\| unmoved\\| occur [0-9]+"
                            "\\| [0-9]+:[0-9]+ \\(?:headline\\|target\\|name\\|start\\|text\\)\\)")
                    lines)
      (let ((file (match-string 1 lines)))
        (concat (substring lines 0 (match-beginning 1))
                (if (member (expand-file-name file directory) files) file "another")
                (match-string 2 lines) "\n")))
     (t lines))))

;;; Places

(defconst orgami-oracle-links--places "places"
  "The workspace of which every text that looks like a link is tried, wherever it is.")

(defun orgami-oracle-links--written (file)
  "Return the position and the text of all that looks like a link to a file in FILE."
  (with-current-buffer (find-file-noselect file)
    (org-with-wide-buffer
     (goto-char (point-min))
     (let ((case-fold-search nil) (found nil))
       (while (re-search-forward "\\[\\[\\|<?file:" nil t)
         (goto-char (match-beginning 0))
         (if (looking-at org-link-any-re)
             (progn
               (push (list (point) (match-string-no-properties 0)) found)
               (goto-char (match-end 0)))
           (goto-char (match-end 0))))
       (nreverse found)))))

(defun orgami-oracle-links-places-dump (name directory profile)
  "Return the dump of the places of links in the workspace NAME, read under PROFILE.
Its files are in DIRECTORY."
  (let* ((directory (file-name-as-directory (file-truename directory)))
         (inhibit-message t)
         (org-link-frame-setup (cons '(file . find-file) org-link-frame-setup))
         (org-agenda-files nil)
         (files (sort (directory-files-recursively directory "\\.org\\'") #'string<)))
    (concat
     "# Written by ./og oracle --update. Do not edit.\n"
     (orgami-oracle-syntax--line "workspace" name)
     (orgami-oracle-syntax--line "profile" (symbol-name profile))
     (mapconcat
      (lambda (file)
        (mapconcat
         (pcase-lambda (`(,position ,text))
           (orgami-oracle-links--kill-buffers directory)
           (with-current-buffer (find-file-noselect file)
             (prog1
                 (concat "\n"
                         (orgami-oracle-syntax--line
                          "place" (concat (file-relative-name file directory) " "
                                          (orgami-oracle-syntax--place position) " " text))
                         (orgami-oracle-links--open directory position))
               (orgami-oracle-links--kill-buffers directory))))
         (prog1 (orgami-oracle-links--written file)
           (orgami-oracle-links--kill-buffers directory))
         ""))
      files ""))))

;;; Workspaces

(defun orgami-oracle-links--files (directory)
  "Return the names of what is in DIRECTORY, with the contents of the files."
  (mapcar (lambda (file)
            (cons (file-relative-name file directory)
                  (unless (file-directory-p file)
                    (with-temp-buffer (insert-file-contents-literally file) (buffer-string)))))
          (directory-files-recursively directory "" t)))

(defun orgami-oracle-links-dump (name directory profile &optional silent)
  "Return the dump of the workspace NAME, which is in DIRECTORY, read under PROFILE.
What is below its directory outside/ is not in the workspace.  If SILENT, the dump has no text of
the files, not even of the links: the workspace stands for real files."
  (let* ((directory (file-name-as-directory (file-truename directory)))
         (inhibit-message t)
         ;; In a session it is `find-file-other-window'; the place is the same.
         (org-link-frame-setup (cons '(file . find-file) org-link-frame-setup))
         (org-agenda-files nil)
         (files (seq-remove (lambda (file) (string-prefix-p "outside/"
                                                            (file-relative-name file directory)))
                            (sort (directory-files-recursively directory "\\.org\\'") #'string<)))
         (blocks nil))
    (dolist (file files)
      (pcase-dolist (`(,position ,type ,text)
                     (prog1 (orgami-oracle-links--of-file file)
                       (orgami-oracle-links--kill-buffers directory)))
        (push
         (concat
          "\n"
          (orgami-oracle-syntax--line
           "link" (concat (file-relative-name file directory) " "
                          ;; The place, the form and the type.
                          (if silent (string-join (take 3 (split-string text " ")) " ") text)))
          (if (not (member (downcase type) orgami-oracle-links--followed))
              "external: yes\n"
            ;; Each link is opened as if it were the first one of a session.
            (orgami-oracle-links--read-ids files)
            (with-current-buffer (find-file-noselect file)
              (let ((lines (orgami-oracle-links--open directory position)))
                (if silent (orgami-oracle-links--without-text lines files directory) lines)))))
         blocks)
        (orgami-oracle-links--kill-buffers directory)))
    (concat "# Written by ./og oracle --update. Do not edit.\n"
            (orgami-oracle-syntax--line "workspace" name)
            (orgami-oracle-syntax--line "profile" (symbol-name profile))
            (mapconcat (lambda (file)
                         (orgami-oracle-syntax--line "file" (file-relative-name file directory)))
                       files "")
            (apply #'concat (nreverse blocks)))))

(defun orgami-oracle-links-run-all ()
  "Write the dump of every workspace of links/.
They are copied below the home directory, so that a path may start with a tilde."
  (let ((root (expand-file-name "~/links/")))
    (copy-directory (expand-file-name "links" orgami-oracle-root) root nil t t)
    (dolist (name (directory-files root nil "\\`[^.]"))
      (let* ((directory (expand-file-name name root))
             (fixture (equal name "demo"))
             (profile (if fixture 'sample-preferences 'org-defaults))
             (before (orgami-oracle-links--files directory)))
        (orgami-oracle--apply-settings profile nil)
        (condition-case failure
            (if (equal name orgami-oracle-links--places)
                (orgami-oracle--write-file
                 (format "links/%s.places" name)
                 (orgami-oracle-links-places-dump name directory profile))
              (orgami-oracle--write-file
               (format "links/%s.links" name)
               (orgami-oracle-links-dump name directory profile fixture)))
          (error (error "links/%s: %s" name (error-message-string failure))))
        (unless (equal before (orgami-oracle-links--files directory))
          (error "links/%s: a link changed a file" name))))))

(provide 'orgami-oracle-links)
;;; orgami-oracle-links.el ends here
