package orgami.app.history;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What other machines brought here, as the state of the window keeps it from one start to the next:
 * identifiers of commits and nothing else, so never a name, a title or a text. Immutable.
 *
 * @param last what the last exchange that brought something brought; empty before the first one
 * @param unopened of what the user has not opened every note yet, the oldest first
 */
public record Received(Optional<Range> last, List<Range> unopened) {
  /** More exchanges than this have their oldest notes lose their marks. */
  static final int MOST = 20;

  public static final Received NONE = new Received(Optional.empty(), List.of());

  private static final Pattern IDENTIFIER = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

  /**
   * The commits of one exchange.
   *
   * @param before the whole identifier of the commit that was checked out before it
   * @param after the same after it; not {@code before}
   */
  public record Range(String before, String after) {
    /**
     * @throws IllegalArgumentException if one of the two is no whole identifier, or they are the
     *     same
     */
    public Range {
      if (!isIdentifier(before) || !isIdentifier(after) || before.equals(after)) {
        throw new IllegalArgumentException("not two commits");
      }
    }

    private static boolean isIdentifier(String text) {
      return IDENTIFIER.matcher(text).matches();
    }

    /** Reads two identifiers; empty if they are not those of two commits. */
    public static Optional<Range> of(String before, String after) {
      return isIdentifier(before) && isIdentifier(after) && !before.equals(after)
          ? Optional.of(new Range(before, after))
          : Optional.empty();
    }

    /** Reads what {@link #text} gave; empty for anything else. */
    public static Optional<Range> read(String text) {
      String[] parts = text.split(" ", -1);
      return parts.length == 2 ? of(parts[0], parts[1]) : Optional.empty();
    }

    /** The two identifiers, for the file of the state. */
    public String text() {
      return before + " " + after;
    }
  }

  public Received {
    Objects.requireNonNull(last);
    unopened = unopened.stream().distinct().toList();
    unopened = List.copyOf(unopened.subList(Math.max(0, unopened.size() - MOST), unopened.size()));
  }

  /** Returns this after one more exchange. */
  public Received with(Range range) {
    List<Range> all = new ArrayList<>(unopened);
    all.remove(range);
    all.add(range);
    return new Received(Optional.of(range), all);
  }

  /** Returns this once the user has opened every note of some exchanges. */
  Received opened(List<Range> ranges) {
    return new Received(last, unopened.stream().filter(range -> !ranges.contains(range)).toList());
  }
}
