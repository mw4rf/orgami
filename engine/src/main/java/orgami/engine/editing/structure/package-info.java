/**
 * The commands of the text editor on the structure of an entry (task M8-T08): headings, keywords,
 * timestamps, levels, order and drawers. Each is a pure function from a text, a caret and the
 * settings of the file to edits; {@link orgami.engine.editing.structure.StructureCommands} has them
 * all.
 *
 * <p>Every byte that a command writes, and the place of the caret after it, is one that Emacs gave
 * in a case {@code edit-structure-*} of {@code oracle/cases}, or in one of the operation that it
 * uses.
 */
package orgami.engine.editing.structure;
