package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Random;

/** F09: {@link SetProperty}, {@link DeleteProperty} and {@link ToggleOrdered}. */
final class F09Cases implements FeatureCases {
  private static final String[] KEYS = {
    "A",
    "a",
    "LOGGING",
    "logging",
    "COOKIE_DATA",
    "LOG_INTO_DRAWER+",
    "A+",
    "Effort",
    "CATEGORY",
    "ID",
    "é",
    "a:b",
    "END",
    "TODO",
    "tags",
    "two words",
    ""
  };

  private static final String[] VALUES = {
    "1", " 1:30 ", "", "nil", ":END:", "* a", "two\nlines", "漢字 \uD83D\uDE00", "todo recursive"
  };

  @Override
  public String feature() {
    return "F09";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-set-property",
        (step, _, entry) -> new SetProperty(holder(entry), step.text(0), step.text(1)),
        "org-delete-property",
        (step, _, entry) -> new DeleteProperty(holder(entry), step.text(0)),
        "org-toggle-ordered-property",
        (_, _, _) -> new ToggleOrdered());
  }

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, _, _) -> anyOfAnEntry(random),
        (random, _, _) ->
            new SetProperty(
                PropertyHolder.FILE, F08Cases.any(random, KEYS), F08Cases.any(random, VALUES)),
        (random, _, _) -> new DeleteProperty(PropertyHolder.ENTRY, F08Cases.any(random, KEYS)),
        (_, _, _) -> new ToggleOrdered());
  }

  static SetProperty anyOfAnEntry(Random random) {
    return new SetProperty(
        PropertyHolder.ENTRY, F08Cases.any(random, KEYS), F08Cases.any(random, VALUES));
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        entry(
            "property-delete-last-before-planning",
            Deviation.refuses(Refusal.TEXT_BECOMES_PLANNING)),
        entry(
            "property-delete-last-before-drawer",
            Deviation.refuses(Refusal.TEXT_BECOMES_PROPERTIES)),
        entry(
            "property-file-level-blank-before-drawer",
            Deviation.refuses(Refusal.UNUSUAL_PROPERTY_DRAWER)));
  }

  /** The start of the file is not an entry. */
  static PropertyHolder holder(int entry) {
    return entry < 0 ? PropertyHolder.FILE : PropertyHolder.ENTRY;
  }
}
