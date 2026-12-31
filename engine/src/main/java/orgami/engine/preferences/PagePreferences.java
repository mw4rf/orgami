package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code ui.page}: a note shown as a page, in the journal and the wiki.
 *
 * @param linksHere whether what links to the page is listed below it
 * @param sections how the sections are when a page is opened
 * @param facts what is said of an entry with its title; the order has no meaning
 * @param keepLineBreaks whether the lines of a paragraph end where they do in the file
 * @param textWidth how wide the page is at most, in the middle, in ems; 0 for all the width
 */
public record PagePreferences(
    boolean linksHere, Sections sections, List<Fact> facts, boolean keepLineBreaks, int textWidth) {
  public static final PagePreferences DEFAULTS =
      new PagePreferences(true, Sections.OPEN, List.of(Fact.values()), false, 0);

  public PagePreferences {
    facts = List.copyOf(facts);
  }

  /** How the sections are when a page is opened. */
  public enum Sections implements PreferenceWord {
    OPEN("open"),
    /** As the file says with {@code #+STARTUP:}, or else {@code startup.folded}. */
    STARTUP("startup");

    private final String word;

    Sections(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What a page says of an entry with its title. */
  public enum Fact implements PreferenceWord {
    STATE("state"),
    PRIORITY("priority"),
    TAGS("tags"),
    DATES("dates");

    private final String word;

    Fact(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
