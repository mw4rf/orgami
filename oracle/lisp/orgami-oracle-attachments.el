;;; orgami-oracle-attachments.el --- Dump attachments and shown images  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; The attachments family of the oracle (plan/M10.md, M10-T15).  Each directory of cases/attachments/
;; is a workspace; its dump says which file each link of type `attachment' means, which links Org
;; shows as an image, and how wide.  The format is described in oracle/README.md.
;;
;; No image is made: Emacs in batch mode has no display.  What Org asks for is noted instead.

;; `org-attach' is loaded when the dumps are made, not before: it adds a type of links, and the other
;; families describe Org as it starts.

;;; Code:

(require 'org)
(require 'org-element)
(require 'orgami-oracle-syntax)
(require 'orgami-oracle-links)

(declare-function orgami-oracle--apply-settings "orgami-oracle" (profile extra))
(declare-function orgami-oracle--write-file "orgami-oracle" (name text))
(declare-function org-attach-expand "org-attach" (file))
(defvar orgami-oracle-root)
(defvar org-attach-id-dir)

(defconst orgami-oracle-attachments--variables
  '(org-attach-id-dir org-attach-use-inheritance org-image-actual-width
    org-startup-with-link-previews)
  "The options whose default values a dump gives.")

(defun orgami-oracle-attachments--images ()
  "Return what Org shows as images in the current buffer, as an alist from places to texts.
A place is where the link is that Org takes the path from; a text is the file and the width."
  (let (noted)
    (cl-letf (((symbol-function 'display-graphic-p) #'always)
              ((symbol-function 'image-flush) #'ignore)
              ((symbol-function 'org--create-inline-image)
               (lambda (file width)
                 (setq noted (cons (file-relative-name file) (if width (format "%s" width) "own")))
                 'image)))
      (let ((org-link-preview-batch-size most-positive-fixnum)
            images)
        (cl-letf* ((preview (symbol-function 'org-link-preview-file))
                   ((symbol-function 'org-link-preview-file)
                    (lambda (overlay path link)
                      (setq noted nil)
                      (prog1 (funcall preview overlay path link)
                        (when noted
                          (push (cons (org-element-begin link) noted) images))))))
          (org-link-preview-region nil t (point-min) (point-max))
          (org-link-preview-clear (point-min) (point-max)))
        images))))

(defun orgami-oracle-attachments--link (link shown sized)
  "Return the block of LINK, an element of the current buffer.
SHOWN and SIZED are the images with Org's default width and with that of the attributes."
  (let* ((begin (org-element-begin link))
         (end (org-element-end link))
         (path (org-element-property :path link))
         (image (lambda (images)
                  (cdr (seq-find (lambda (one) (and (<= begin (car one)) (< (car one) end))) images))))
         (attached (lambda ()
                     (org-with-point-at begin (file-relative-name (org-attach-expand path)))))
         (usual (and (equal (org-element-property :type link) "attachment") (funcall attached)))
         (other (lambda (name file)
                  (and (not (equal file usual)) (orgami-oracle-syntax--line name file)))))
    (concat
     "\n"
     (orgami-oracle-syntax--line
      "link" (concat (orgami-oracle-syntax--place begin) (orgami-oracle-syntax--link link)))
     (when usual
       (concat
        (orgami-oracle-syntax--line "attached" usual)
        (funcall other "inherited" (let ((org-use-property-inheritance t)) (funcall attached)))
        (funcall other "store" (let ((org-attach-id-dir "store")) (funcall attached)))))
     (orgami-oracle-syntax--line "image" (car (funcall image shown)))
     (orgami-oracle-syntax--line
      "width"
      (let ((width (cdr (funcall image sized))))
        (unless (member (cdr (funcall image shown)) '(nil "own")) (error "A width by default"))
        (and (not (equal width "own")) width))))))

(defun orgami-oracle-attachments-dump (name directory profile)
  "Return the dump of the workspace NAME, which is in DIRECTORY, read under PROFILE."
  (concat
   "# Written by ./og oracle --update. Do not edit.\n"
   (orgami-oracle-syntax--line "workspace" name)
   (orgami-oracle-syntax--line "profile" (symbol-name profile))
   (mapconcat (lambda (variable)
                (orgami-oracle-syntax--line
                 (symbol-name variable)
                 (format "%S" (eval (car (get variable 'standard-value)) t))))
              orgami-oracle-attachments--variables "")
   (mapconcat
    (lambda (file)
      (with-current-buffer (find-file-noselect file)
        (prog1
            (concat
             "\n"
             (orgami-oracle-syntax--line "file" (file-relative-name file directory))
             (orgami-oracle-syntax--line
              "images" (if org-startup-with-link-previews "shown" "hidden"))
             (let ((shown (orgami-oracle-attachments--images))
                   (sized (let ((org-image-actual-width nil))
                            (orgami-oracle-attachments--images))))
               (string-join
                (org-element-map (org-element-parse-buffer) 'link
                  (lambda (link) (orgami-oracle-attachments--link link shown sized))
                  nil nil nil t))))
          (set-buffer-modified-p nil)
          (kill-buffer))))
    (sort (directory-files-recursively directory "\\.org\\'") #'string<)
    "")))

(defun orgami-oracle-attachments-run-all ()
  "Write the dump of every workspace of attachments/, copied below the home directory."
  (require 'org-attach)
  (let ((root (file-name-as-directory (file-truename (expand-file-name "~/")))))
    (setq root (expand-file-name "attachments/" root))
    (copy-directory (expand-file-name "attachments" orgami-oracle-root) root nil t t)
    (dolist (name (directory-files root nil "\\`[^.]"))
      (let* ((directory (file-name-as-directory (expand-file-name name root)))
             (before (orgami-oracle-links--files directory)))
        (orgami-oracle--apply-settings 'org-defaults nil)
        (orgami-oracle--write-file
         (format "attachments/%s.attachments" name)
         (orgami-oracle-attachments-dump name directory 'org-defaults))
        (unless (equal before (orgami-oracle-links--files directory))
          (error "attachments/%s: a file has changed" name))))))

(provide 'orgami-oracle-attachments)
;;; orgami-oracle-attachments.el ends here
