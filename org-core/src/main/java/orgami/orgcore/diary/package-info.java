/**
 * The expressions of the Emacs diary that are plain data (DEC-043): a closed list of forms, whose
 * arguments are numbers, {@code t}, {@code nil}, texts and quoted lists of numbers. They are read,
 * never evaluated. What is outside this grammar is no expression here, and never an exception.
 *
 * <p>Everything here is immutable, and no {@code toString} shows text of a file.
 */
package orgami.orgcore.diary;
