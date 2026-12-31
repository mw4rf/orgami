package orgami.engine.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Section {@code capture}: how new entries are made.
 *
 * @param position where a new entry goes under its target, unless the template says otherwise
 * @param askedPosition what is proposed where the position is asked for; never {@link Position#ASK}
 * @param defaultTemplate the name of the template that a new form starts with; it may be that of no
 *     template
 * @param defaultKeyword the state of a new entry without a template
 * @param defaultTags the tags of a new entry without a template
 * @param suggest the place that is proposed where it is asked for
 * @param recentCount how many of the last places are offered
 * @param after what happens once the entry is written
 * @param keepDraft whether a form that is left keeps what was typed for the next time
 * @param showPreview whether the form shows the lines that it would add
 */
public record CapturePreferences(
    Position position,
    Position askedPosition,
    Optional<String> defaultTemplate,
    Optional<String> defaultKeyword,
    List<String> defaultTags,
    Suggestion suggest,
    int recentCount,
    After after,
    boolean keepDraft,
    boolean showPreview,
    List<Template> templates) {
  /** The most places that {@link #recentCount} may ask for. */
  public static final int MOST_RECENT = 20;

  public static final CapturePreferences DEFAULTS =
      new CapturePreferences(
          Position.FIRST_CHILD,
          Position.FIRST_CHILD,
          Optional.empty(),
          Optional.empty(),
          List.of(),
          Suggestion.RECENT,
          6,
          After.NOTICE,
          true,
          true,
          List.of());

  public CapturePreferences {
    defaultTags = List.copyOf(defaultTags);
    templates = List.copyOf(templates);
  }

  /** The place that is proposed for a new entry. */
  public enum Suggestion implements PreferenceWord {
    /** The last one, else the file in sight. */
    RECENT("recent"),
    /** The file in sight, else the last place. */
    CURRENT_FILE("current-file"),
    /** The first file, always the same one. */
    FIRST_FILE("first-file");

    private final String word;

    Suggestion(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What happens once a new entry is written. */
  public enum After implements PreferenceWord {
    /** A notice says where it is. */
    NOTICE("notice"),
    /** The window goes to its file. */
    SHOW("show"),
    NOTHING("nothing");

    private final String word;

    After(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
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
