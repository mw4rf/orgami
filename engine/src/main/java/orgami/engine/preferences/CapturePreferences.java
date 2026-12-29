package orgami.engine.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Section {@code capture}: how new entries are made.
 *
 * @param position where a new entry goes under its target, unless the template says otherwise
 */
public record CapturePreferences(Position position, List<Template> templates) {
  public static final CapturePreferences DEFAULTS =
      new CapturePreferences(Position.FIRST_CHILD, List.of());

  public CapturePreferences {
    templates = List.copyOf(templates);
  }

  /** The place of a new entry among its siblings. */
  public enum Position implements PreferenceWord {
    FIRST_CHILD("first-child"),
    LAST_CHILD("last-child"),
    /** Among the open siblings, from the latest date to the earliest. */
    BY_DATE_DESC("by-date-desc"),
    ASK("ask");

    private final String word;

    Position(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What a template does with a date. */
  public enum DateChoice implements PreferenceWord {
    NONE("none"),
    TODAY("today"),
    ASK("ask");

    private final String word;

    DateChoice(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Where a template puts the new entry. */
  public sealed interface Target {
    /**
     * A file, or a heading of it.
     *
     * @param path relative to a workspace root
     * @param outline titles from the top level down to the heading; empty for the file itself
     */
    record InFile(String path, List<String> outline) implements Target {
      public InFile {
        outline = List.copyOf(outline);
      }
    }

    /**
     * The day of an Org date tree in a file.
     *
     * @param path relative to a workspace root
     * @param outline titles from the top level down to the heading that has the tree; empty if it
     *     is at the top level
     */
    record InDateTree(String path, List<String> outline) implements Target {
      public InDateTree {
        outline = List.copyOf(outline);
      }
    }

    /** Under the selected entry. */
    record UnderSelected() implements Target {}

    /** Asked for each time. */
    record Asked() implements Target {}
  }

  /**
   * What the capture dialog starts with.
   *
   * @param key selection key, one character or more
   * @param keyword the task keyword; empty for a plain heading
   * @param position empty for {@link CapturePreferences#position}
   */
  public record Template(
      String name,
      Optional<String> key,
      Target target,
      Optional<String> keyword,
      List<String> tags,
      DateChoice scheduled,
      DateChoice deadline,
      Map<String, String> properties,
      String body,
      Optional<Position> position) {
    public Template {
      tags = List.copyOf(tags);
      properties = Copies.ordered(properties);
    }
  }
}
