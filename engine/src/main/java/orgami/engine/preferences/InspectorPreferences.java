package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code ui.inspector}: the details of the selected entry.
 *
 * @param sections those that are shown under the title of the entry, in their order, each once
 * @param showSource whether the source of the entry is open at first
 */
public record InspectorPreferences(List<Section> sections, boolean showSource) {
  public static final InspectorPreferences DEFAULTS =
      new InspectorPreferences(List.of(Section.values()), false);

  public InspectorPreferences {
    sections = List.copyOf(sections);
  }

  /** A part of the details, in the order that they have by themselves. */
  public enum Section implements PreferenceWord {
    STATE("state"),
    PRIORITY("priority"),
    TAGS("tags"),
    /** The planned dates, and the one of the closing. */
    DATES("dates"),
    PROPERTIES("properties"),
    CLOCK("clock"),
    /** What links to the entry. */
    LINKS("links"),
    LOG("log"),
    /** The category, the file, the headings above and the identifier. */
    PLACE("place"),
    SOURCE("source");

    private final String word;

    Section(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
