/**
 * What is computed from the versions of a note (plan/UI.md §15). Which entries of two versions are
 * the same, and what changed between them, are pure functions of texts that someone else has read.
 * What is said of the folder is read from the repository, through {@link
 * orgami.engine.git.Repository} only. Nothing here writes anything.
 *
 * <p>Offsets are in UTF-16 units of the decoded text, as everywhere in the engine. No {@code
 * toString} shows text of a file.
 */
package orgami.engine.history;
