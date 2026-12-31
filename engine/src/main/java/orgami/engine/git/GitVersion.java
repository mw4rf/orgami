package orgami.engine.git;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The version of the user's git. What a vendor adds to it is left out. */
public record GitVersion(int major, int minor, int patch) implements Comparable<GitVersion> {
  /** The first that merges two commits without touching a file. */
  private static final GitVersion REHEARSES_MERGES = new GitVersion(2, 38, 0);

  private static final Pattern ANSWER =
      Pattern.compile("git version (\\d{1,6})\\.(\\d{1,6})(?:\\.(\\d{1,6}))?\\b.*", Pattern.DOTALL);

  private static final Comparator<GitVersion> ORDER =
      Comparator.comparingInt(GitVersion::major)
          .thenComparingInt(GitVersion::minor)
          .thenComparingInt(GitVersion::patch);

  /** Reads the answer of {@code git version}; empty if it has another form. */
  public static Optional<GitVersion> parse(String answer) {
    Matcher matcher = ANSWER.matcher(answer);
    if (!matcher.matches()) {
      return Optional.empty();
    }
    String patch = matcher.group(3);
    return Optional.of(
        new GitVersion(
            Integer.parseInt(matcher.group(1)),
            Integer.parseInt(matcher.group(2)),
            patch == null ? 0 : Integer.parseInt(patch)));
  }

  /** Whether it has {@code merge-tree --write-tree}. */
  public boolean rehearsesMerges() {
    return compareTo(REHEARSES_MERGES) >= 0;
  }

  @Override
  public int compareTo(GitVersion other) {
    return ORDER.compare(this, other);
  }
}
