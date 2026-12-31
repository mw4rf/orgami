/**
 * Runs the user's own {@code git}: the only door to that program (DEC-019, DEC-050).
 *
 * <p>Nothing here writes a file or edits a {@code .git} directory: only {@code git} does, as
 * another program would (plan/SAFETY.md §7), save for the lock of DEC-042. What git answers may be
 * the text of the user's files: it goes to the caller and never to a log.
 */
package orgami.engine.git;
