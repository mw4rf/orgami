package orgami.engine.operations;

import java.util.Optional;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.tree.Document;

/**
 * What the commands of the text editor need of the rules of the operations, where no operation has
 * the same effect. Pure functions.
 */
public final class EditorParts {
  private EditorParts() {}

  /** Returns why a timestamp cannot be written, if it cannot. */
  public static Optional<Refusal> defect(When when, FormatPreferences format) {
    return when.defect()
        .or(() ->
            new Stamps(format).canWriteDayNames()
                ? Optional.empty()
                : Optional.of(Refusal.DAY_NAMES_MISSING));
  }

  /** Returns a timestamp for which there is no {@link #defect}. */
  public static String stamp(boolean active, When when, FormatPreferences format) {
    return new Stamps(format)
        .stamp(
            active,
            when.date().toLocalDate().orElseThrow(),
            when.start(),
            when.end(),
            Optional.empty(),
            Optional.empty())
        .format();
  }

  /**
   * Returns the repeater and the warning of a timestamp that stay when another date is typed over
   * it, with the space before them; an empty text if it has none, and nothing if it has a part that
   * would be lost.
   */
  public static Optional<String> keptCookies(String timestamp) {
    return StampText.of(timestamp)
        .filter(StampText::hasSingleSpaces)
        .map(stamp -> stamp.retyped().cookies());
  }

  /** Returns whether a file uses odd levels only. */
  public static boolean oddLevels(Document document) {
    return StructureOptions.of(document).oddLevels();
  }

  /** Returns the blanks before the lines of a new property drawer. */
  public static String propertyMargin(Document document, int entry, FormatPreferences format) {
    PlanBuilder unused = new PlanBuilder(document);
    return Metadata.margin(new Metadata(unused, entry, format.adaptIndentation()).indentation());
  }
}
