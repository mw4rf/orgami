/**
 * What is computed from the versions of a note (plan/UI.md §15), as pure functions of texts that
 * someone else has read: which entries of two versions are the same, and what changed between them.
 * Nothing here opens a file or runs a program, except {@link orgami.engine.history.EntryHistory}
 * and {@link orgami.engine.history.TextAge}, which ask a {@link orgami.engine.git.Repository}.
 *
 * <p>Offsets are in UTF-16 units of the decoded text, as everywhere in the engine. No {@code
 * toString} shows text of a file.
 */
package orgami.engine.history;
