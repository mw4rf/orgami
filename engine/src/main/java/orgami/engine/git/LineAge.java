package orgami.engine.git;

import java.time.Instant;

/**
 * Where a line of a file comes from.
 *
 * @param commit the identifier of the commit that last changed the line
 * @param instant when that commit was written, as {@link Commit#instant()}
 */
public record LineAge(String commit, Instant instant) {}
