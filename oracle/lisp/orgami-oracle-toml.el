;;; orgami-oracle-toml.el --- Strict reader for a subset of TOML  -*- lexical-binding: t; coding: utf-8 -*-

;;; Commentary:

;; Emacs ships no TOML parser and the build has none.  This reader covers what the preferences
;; use: tables, arrays of tables, dotted and quoted keys, one-line strings, integers, decimals,
;; booleans, arrays and inline tables.  Anything else is an error, never skipped: a setting lost
;; here would produce a wrong expectation.
;;
;; Tables become hash tables (keys in file order), arrays become vectors, true is t, false is
;; `:false'.

;;; Code:

(defun orgami-oracle-toml-parse (text)
  "Return the table described by the TOML document TEXT."
  (with-temp-buffer
    (insert text)
    (goto-char (point-min))
    (let* ((root (orgami-oracle-toml--table))
           (current root)
           (declared (orgami-oracle-toml--table)))
      (orgami-oracle-toml--skip-lines)
      (while (not (eobp))
        (cond
         ((looking-at-p "\\[\\[") (setq current (orgami-oracle-toml--array-header root)))
         ((looking-at-p "\\[") (setq current (orgami-oracle-toml--header root declared)))
         (t (orgami-oracle-toml--pair current)))
        (skip-chars-forward " \t")
        (unless (looking-at-p "#\\|\r?\n\\|\\'")
          (orgami-oracle-toml--error "unexpected text after the statement"))
        (orgami-oracle-toml--skip-lines))
      root)))

(defun orgami-oracle-toml-get (table path)
  "Return the value at PATH, for example \"log.done\", in TABLE; nil when absent."
  (let ((value table))
    (dolist (key (split-string path "\\.") value)
      (setq value (and (hash-table-p value) (gethash key value))))))

(defun orgami-oracle-toml-merge (base overlay)
  "Return a table with the content of BASE replaced or completed by OVERLAY.
Tables are merged; any other value of OVERLAY replaces the one of BASE."
  (let ((merged (copy-hash-table base)))
    (maphash (lambda (key value)
               (let ((old (gethash key merged)))
                 (puthash key
                          (if (and (hash-table-p old) (hash-table-p value))
                              (orgami-oracle-toml-merge old value)
                            value)
                          merged)))
             overlay)
    merged))

(defun orgami-oracle-toml--table ()
  "Return an empty table."
  (make-hash-table :test #'equal))

(defun orgami-oracle-toml--error (message)
  "Signal MESSAGE with the current line number."
  (error "TOML line %d: %s" (line-number-at-pos) message))

(defun orgami-oracle-toml--skip-lines ()
  "Skip white space, line ends and comments."
  (while (looking-at "[ \t]+\\|\r?\n\\|#.*")
    (goto-char (match-end 0))))

(defun orgami-oracle-toml--expect (string)
  "Move over STRING or fail."
  (if (looking-at-p (regexp-quote string))
      (forward-char (length string))
    (orgami-oracle-toml--error (format "expected %s" string))))

(defun orgami-oracle-toml--key ()
  "Read a key and return its parts as a list."
  (let (parts (more t))
    (while more
      (skip-chars-forward " \t")
      (push (cond ((looking-at-p "[\"']") (orgami-oracle-toml--string))
                  ((looking-at "[A-Za-z0-9_-]+")
                   (goto-char (match-end 0))
                   (match-string-no-properties 0))
                  (t (orgami-oracle-toml--error "expected a key")))
            parts)
      (skip-chars-forward " \t")
      (if (eq (char-after) ?.)
          (forward-char)
        (setq more nil)))
    (nreverse parts)))

(defun orgami-oracle-toml--descend (table parts)
  "Return the table at PARTS under TABLE, creating what is missing.
The name of an array of tables stands for its last element."
  (dolist (part parts table)
    (let ((next (gethash part table)))
      (cond ((null next)
             (setq next (orgami-oracle-toml--table))
             (puthash part next table))
            ((and (vectorp next) (> (length next) 0))
             (setq next (aref next (1- (length next))))))
      (unless (hash-table-p next)
        (orgami-oracle-toml--error (format "%s is not a table" part)))
      (setq table next))))

(defun orgami-oracle-toml--header (root declared)
  "Read a [table] header; return the table under ROOT.
DECLARED holds the tables already opened, since a table is opened once."
  (orgami-oracle-toml--expect "[")
  (let* ((parts (orgami-oracle-toml--key))
         (table (orgami-oracle-toml--descend root parts)))
    (orgami-oracle-toml--expect "]")
    ;; Keyed by table, not by name: [x.y] may appear once under each [[x]].
    (when (memq table (gethash parts declared))
      (orgami-oracle-toml--error (format "table %s opened twice" (string-join parts "."))))
    (push table (gethash parts declared))
    table))

(defun orgami-oracle-toml--array-header (root)
  "Read an [[array of tables]] header; return the new element under ROOT."
  (orgami-oracle-toml--expect "[[")
  (let* ((parts (orgami-oracle-toml--key))
         (parent (orgami-oracle-toml--descend root (butlast parts)))
         (name (car (last parts)))
         (elements (gethash name parent []))
         (element (orgami-oracle-toml--table)))
    (orgami-oracle-toml--expect "]]")
    (unless (and (vectorp elements) (seq-every-p #'hash-table-p elements))
      (orgami-oracle-toml--error (format "%s is not an array of tables" name)))
    (puthash name (vconcat elements (vector element)) parent)
    element))

(defun orgami-oracle-toml--pair (table)
  "Read `key = value' into TABLE."
  (let* ((parts (orgami-oracle-toml--key))
         (owner (orgami-oracle-toml--descend table (butlast parts)))
         (name (car (last parts))))
    (unless (eq (gethash name owner 'absent) 'absent)
      (orgami-oracle-toml--error (format "key %s defined twice" name)))
    (orgami-oracle-toml--expect "=")
    (skip-chars-forward " \t")
    (puthash name (orgami-oracle-toml--value) owner)))

(defun orgami-oracle-toml--value ()
  "Read a value."
  (cond
   ((looking-at-p "\"\"\"\\|'''") (orgami-oracle-toml--error "multi-line strings are not supported"))
   ((looking-at-p "[\"']") (orgami-oracle-toml--string))
   ((eq (char-after) ?\[) (orgami-oracle-toml--array))
   ((eq (char-after) ?{) (orgami-oracle-toml--inline-table))
   ((looking-at "[^], \t\r\n#}]+")
    (let ((word (match-string-no-properties 0)))
      (prog1
          (let ((case-fold-search nil))
            (cond
             ((equal word "true") t)
             ((equal word "false") :false)
             ((string-match-p "\\`[+-]?\\(?:0\\|[1-9][0-9]*\\)\\(?:\\.[0-9]+\\)?\\'" word)
              (string-to-number word))
             (t (orgami-oracle-toml--error (format "unsupported value %s" word)))))
        (forward-char (length word)))))
   (t (orgami-oracle-toml--error "expected a value"))))

(defun orgami-oracle-toml--string ()
  "Read a one-line string, basic or literal."
  (cond
   ((looking-at "'\\([^'\r\n]*\\)'")
    (goto-char (match-end 0))
    (match-string-no-properties 1))
   ((looking-at "\"\\(\\(?:[^\"\\\r\n]\\|\\\\.\\)*\\)\"")
    (let ((raw (match-string-no-properties 1))
          (end (match-end 0)))
      (prog1
          (replace-regexp-in-string
           "\\\\\\(?:u[0-9A-Fa-f]\\{4\\}\\|U[0-9A-Fa-f]\\{8\\}\\|.\\)"
           #'orgami-oracle-toml--unescape raw t t)
        (goto-char end))))
   (t (orgami-oracle-toml--error "unterminated string"))))

(defun orgami-oracle-toml--unescape (escape)
  "Return the text that ESCAPE, a backslash sequence, stands for."
  (let ((simple '((?\" . "\"") (?\\ . "\\") (?n . "\n") (?t . "\t") (?r . "\r") (?b . "\b")
                  (?f . "\f"))))
    (cond ((> (length escape) 2) (string (string-to-number (substring escape 2) 16)))
          ((cdr (assq (aref escape 1) simple)))
          (t (orgami-oracle-toml--error (format "unknown escape %s" escape))))))

(defun orgami-oracle-toml--array ()
  "Read an array, possibly on several lines."
  (orgami-oracle-toml--expect "[")
  (let (values)
    (orgami-oracle-toml--skip-lines)
    (while (not (eq (char-after) ?\]))
      (push (orgami-oracle-toml--value) values)
      (orgami-oracle-toml--skip-lines)
      (unless (eq (char-after) ?\])
        (orgami-oracle-toml--expect ",")
        (orgami-oracle-toml--skip-lines)))
    (forward-char)
    (vconcat (nreverse values))))

(defun orgami-oracle-toml--inline-table ()
  "Read an inline table."
  (orgami-oracle-toml--expect "{")
  (let ((table (orgami-oracle-toml--table)))
    (skip-chars-forward " \t")
    (while (not (eq (char-after) ?}))
      (orgami-oracle-toml--pair table)
      (skip-chars-forward " \t")
      (unless (eq (char-after) ?})
        (orgami-oracle-toml--expect ",")
        (skip-chars-forward " \t")))
    (forward-char)
    table))

(provide 'orgami-oracle-toml)
;;; orgami-oracle-toml.el ends here
