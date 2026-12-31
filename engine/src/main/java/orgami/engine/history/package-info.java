/**
 * What is computed from the versions of a note (plan/UI.md §15). Some classes find versions and
 * say so: they ask a {@link orgami.engine.git.Repository}, and {@link
 * orgami.engine.history.Timeline} the store too. The rest are pure functions of texts that someone
 * else has read: which entries of two versions are the same, what changed between them, how three
 * of them merge. Nothing here writes.
 *
 * <p>Offsets are in UTF-16 units of the decoded text, as everywhere in the engine. No {@code
 * toString} shows text of a file.
 */
package orgami.engine.history;
