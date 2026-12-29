/**
 * The table commands of the editor (plan/M8.md, M8-T10): {@link
 * orgami.engine.editing.tables.TableCommand} takes the text of the buffer and the caret, and
 * returns the edits and the new caret. It changes no file; the editor saves its text later.
 *
 * <p>The bytes written and the place of the caret are those of Emacs, shown by the cases {@code
 * edit-table-*} of the oracle. Formulas are kept and never evaluated (DEC-034).
 */
package orgami.engine.editing.tables;
