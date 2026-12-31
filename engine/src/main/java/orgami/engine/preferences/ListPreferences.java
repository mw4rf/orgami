package orgami.engine.preferences;

import java.util.List;
import java.util.OptionalInt;

/**
 * Section {@code lists}: the rows of entries in the lists.
 *
 * @param tags which tags of an entry its row has
 * @param showCategory whether a row has the category, where nothing else says it
 * @param showPriority whether a row has the priority
 * @param dates the planned dates that a row may have; what the agenda lists an entry for besides
 *     them is always there
 * @param doneStyle how the title of a finished task looks
 * @param keywordClick what a click on the state of a row does
 * @param openIn where an entry that is opened from a list is shown
 * @param openWith what opens an entry with the pointer
 * @param defaultSort the order of a block of a view that names none, as {@code sort} of a block
 * @param soonDays how many days before its day a deadline is shown as near; empty for {@link
 *     AgendaPreferences#deadlineWarningDays}
 * @param habitGraph whether the row of a habit has its graph
 * @param stickyTitles whether the title of a group stays in sight above its rows
 */
public record ListPreferences(
    Tags tags,
    boolean showCategory,
    boolean showPriority,
    List<Date> dates,
    DoneStyle doneStyle,
    KeywordClick keywordClick,
    OpenIn openIn,
    OpenWith openWith,
    List<String> defaultSort,
    OptionalInt soonDays,
    boolean habitGraph,
    boolean stickyTitles) {
  public static final ListPreferences DEFAULTS =
      new ListPreferences(
          Tags.OWN,
          true,
          true,
          List.of(Date.values()),
          DoneStyle.DIM,
          KeywordClick.MENU,
          OpenIn.EDITOR,
          OpenWith.DOUBLE_CLICK,
          List.of(),
          OptionalInt.empty(),
          true,
          true);

  public ListPreferences {
    dates = List.copyOf(dates);
    defaultSort = List.copyOf(defaultSort);
  }

  /**
   * Returns the criteria that order a block: its own ones, else those of {@link #defaultSort}. A
   * block of the agenda has the order of the agenda.
   */
  public List<String> sortOf(ViewPreferences.Block block) {
    return block.sort().isEmpty() && block.agenda().isEmpty() ? defaultSort : block.sort();
  }

  /** Returns how many days before its day a deadline is near. */
  public int soonDays(AgendaPreferences agenda) {
    // Org gives the sign another meaning, which has nothing to do with a colour.
    return soonDays.orElse(Math.abs(agenda.deadlineWarningDays()));
  }

  /** Which tags of an entry are shown. */
  public enum Tags implements PreferenceWord {
    /** Those of its title line. */
    OWN("own"),
    /** Its own ones, then those of the entries around it and of the file. */
    ALL("all"),
    NONE("none");

    private final String word;

    Tags(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A planned date. */
  public enum Date implements PreferenceWord {
    SCHEDULED("scheduled"),
    DEADLINE("deadline"),
    CLOSED("closed");

    private final String word;

    Date(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The look of a finished task. */
  public enum DoneStyle implements PreferenceWord {
    /** In a pale colour. */
    DIM("dim"),
    /** Pale and struck through. */
    STRIKE("strike"),
    /** Like any other. */
    PLAIN("plain");

    private final String word;

    DoneStyle(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What a click on a state does. */
  public enum KeywordClick implements PreferenceWord {
    /** It shows the states to choose from. */
    MENU("menu"),
    /** It gives the next state. */
    NEXT("next");

    private final String word;

    KeywordClick(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Where an entry is shown. */
  public enum OpenIn implements PreferenceWord {
    /** Its text, in the editor. */
    EDITOR("editor"),
    /** Its place in the outline of its file. */
    OUTLINE("outline"),
    /** Its details, beside the list. */
    INSPECTOR("inspector");

    private final String word;

    OpenIn(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What opens an entry. */
  public enum OpenWith implements PreferenceWord {
    DOUBLE_CLICK("double-click"),
    CLICK("click");

    private final String word;

    OpenWith(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
