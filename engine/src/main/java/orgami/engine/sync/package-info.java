/**
 * Runs the user's {@code git} for the manual "Sync" command (DEC-019, DEC-036).
 *
 * <p>Nothing here writes a file or edits a {@code .git} directory: only {@code git} does, as
 * another program would (plan/SAFETY.md §7). No command that throws work away or rewrites history
 * is ever given to it. What leaves this package holds paths, counts, exit codes and messages of git
 * itself, never file content.
 */
package orgami.engine.sync;
