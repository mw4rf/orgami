package orgami.engine.operations;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.TreeMap;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Document;

/**
 * Creates the heading of a day in the date tree of a file, with those of its month and its year, as
 * {@code org-datetree-find-date-create} does (plan/FIDELITY.md, F11; oracle {@code
 * datetree-create-*}). Nothing changes if the day is there.
 *
 * <p>The tree is under the first heading that has the property {@code DATE_TREE}, or at the top
 * level. For a file that does not exist, use {@code OperationRequests.creating}.
 */
public record CreateDay(LocalDate day) implements Operation {
  public CreateDay {
    Objects.requireNonNull(day);
  }

  /**
   * Returns the heading of a day, as its place in {@code Document.allEntries}; empty if this
   * operation would create it, or refuse to.
   */
  public static OptionalInt find(OrgFile file, LocalDate day) {
    Document document = file.document();
    if (DateTree.hasFileProperty(document)) {
      return OptionalInt.empty();
    }
    // The names of the headings to create do not matter to find one.
    DateTree tree =
        DateTree.find(document, HeadingLevels.of(document), Optional.empty(), day, Locale.ROOT);
    return tree.missing().isEmpty() ? OptionalInt.of(tree.entry()) : OptionalInt.empty();
  }

  /** Returns every day that {@link #find} finds with its heading, in one pass over the file. */
  public static SortedMap<LocalDate, Integer> all(OrgFile file) {
    SortedMap<LocalDate, Integer> days = new TreeMap<>();
    if (!DateTree.hasFileProperty(file.document())) {
      DateTree.all(file.document())
          .forEach((number, entry) -> {
            try {
              days.put(LocalDate.parse(number), entry);
            } catch (DateTimeParseException e) {
              // Such as the 30th of February: no day has this heading.
            }
          });
    }
    return days;
  }

  @Override
  public String name() {
    return "create-day";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    var format = situation.preferences().format();
    Optional<Refusal> obstacle = DateTree.obstacle(document, day, format, true);
    if (obstacle.isPresent()) {
      PlanBuilder plan = new PlanBuilder(document);
      plan.refuse(obstacle.get(), 0);
      return plan.build();
    }
    DateTree tree =
        DateTree.find(
            document, HeadingLevels.of(document), Optional.empty(), day, format.dayNames());
    return tree.plan(situation);
  }
}
