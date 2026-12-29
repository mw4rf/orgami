package orgami.engine.operations;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.CapturePreferences.DateChoice;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * Makes a {@link CaptureEntry} from a template of the preferences (plan/CONFIG.md §8).
 *
 * <p>Call {@link #asked}, ask the user for that and for the title, then {@link #fill}. Show {@link
 * CaptureEntry#preview} of the result, and submit the same operation: both have the same lines.
 * Pure: the day comes from the caller.
 */
public final class CaptureTemplates {
  private CaptureTemplates() {}

  /** What a template leaves to the user, besides the title. */
  public enum Asked {
    DESTINATION,
    POSITION,
    SCHEDULED,
    DEADLINE
  }

  /**
   * A file and a place in it.
   *
   * @param path relative to a workspace root; empty for the file of the selected entry
   */
  public record Destination(Optional<String> path, CaptureEntry.Target target) {
    /**
     * @throws IllegalArgumentException if the path is missing, or is there for the selected entry
     */
    public Destination {
      if (path.isEmpty() != target instanceof CaptureEntry.Target.UnderSelected) {
        throw new IllegalArgumentException("only the selected entry has its file");
      }
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Destination[target=" + target + "]";
    }
  }

  /**
   * What the user says.
   *
   * @param destination needed if it is asked for, else ignored; so is the position
   * @param scheduled empty for no date; ignored if it is not asked for, as the deadline is
   */
  public record Answers(
      String title,
      Optional<Destination> destination,
      Optional<CaptureEntry.Position> position,
      Optional<NewEntry.PlannedDate> scheduled,
      Optional<NewEntry.PlannedDate> deadline) {
    public Answers {
      Objects.requireNonNull(title);
      Objects.requireNonNull(destination);
      Objects.requireNonNull(position);
      Objects.requireNonNull(scheduled);
      Objects.requireNonNull(deadline);
    }

    /** For a template that asks for nothing. */
    public static Answers titled(String title) {
      return new Answers(
          title, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Answers[title=" + title.length() + "]";
    }
  }

  /**
   * An operation and the file that it is for.
   *
   * @param path relative to a workspace root; empty for the file of the selected entry
   */
  public record Draft(Optional<String> path, CaptureEntry operation) {
    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Draft[operation=" + operation + "]";
    }
  }

  /** Returns the first template that has a selection key. */
  public static Optional<Template> find(Preferences preferences, String key) {
    return preferences.capture().templates().stream()
        .filter(template -> template.key().filter(key::equals).isPresent())
        .findFirst();
  }

  /** Returns what the user must be asked for before {@link #fill}. */
  public static Set<Asked> asked(Preferences preferences, Template template) {
    Set<Asked> asked = EnumSet.noneOf(Asked.class);
    if (template.target() instanceof CapturePreferences.Target.Asked) {
      asked.add(Asked.DESTINATION);
    }
    if (position(preferences, template) == CapturePreferences.Position.ASK) {
      asked.add(Asked.POSITION);
    }
    if (template.scheduled() == DateChoice.ASK) {
      asked.add(Asked.SCHEDULED);
    }
    if (template.deadline() == DateChoice.ASK) {
      asked.add(Asked.DEADLINE);
    }
    return asked;
  }

  /**
   * Returns the operation that a template gives with the answers of the user.
   *
   * @param today the day of the date tree, and of the dates that are {@code today}
   * @throws IllegalArgumentException if a destination or a position is asked for and not answered
   */
  public static Draft fill(
      Preferences preferences, Template template, LocalDate today, Answers answers) {
    Destination destination = destination(template, today, answers);
    CaptureEntry.Position position =
        switch (position(preferences, template)) {
          case FIRST_CHILD -> CaptureEntry.Position.FIRST;
          case LAST_CHILD -> CaptureEntry.Position.LAST;
          case BY_DATE_DESC -> CaptureEntry.Position.BY_DATE_DESC;
          case ASK -> answers.position().orElseThrow(() -> unanswered(Asked.POSITION));
        };
    List<Property> properties =
        template.properties().entrySet().stream()
            .map(property -> new Property(property.getKey(), property.getValue()))
            .toList();
    NewEntry entry =
        new NewEntry(
            template.keyword(),
            Optional.empty(),
            answers.title(),
            template.tags(),
            date(template.scheduled(), today, answers.scheduled()),
            date(template.deadline(), today, answers.deadline()),
            properties,
            template.body());
    return new Draft(destination.path(), new CaptureEntry(destination.target(), position, entry));
  }

  private static CapturePreferences.Position position(Preferences preferences, Template template) {
    return template.position().orElse(preferences.capture().position());
  }

  private static Destination destination(Template template, LocalDate today, Answers answers) {
    return switch (template.target()) {
      case CapturePreferences.Target.InFile(String path, List<String> outline) ->
          new Destination(
              Optional.of(path),
              outline.isEmpty()
                  ? new CaptureEntry.Target.TopLevel()
                  : new CaptureEntry.Target.UnderOutline(outline));
      case CapturePreferences.Target.InDateTree(String path, List<String> outline) ->
          new Destination(Optional.of(path), new CaptureEntry.Target.InDateTree(today, outline));
      case CapturePreferences.Target.UnderSelected() ->
          new Destination(Optional.empty(), new CaptureEntry.Target.UnderSelected());
      case CapturePreferences.Target.Asked() ->
          answers.destination().orElseThrow(() -> unanswered(Asked.DESTINATION));
    };
  }

  private static Optional<NewEntry.PlannedDate> date(
      DateChoice choice, LocalDate today, Optional<NewEntry.PlannedDate> answer) {
    return switch (choice) {
      case NONE -> Optional.empty();
      case TODAY -> Optional.of(NewEntry.PlannedDate.of(When.day(OrgDate.of(today))));
      case ASK -> answer;
    };
  }

  private static IllegalArgumentException unanswered(Asked what) {
    return new IllegalArgumentException("not answered: " + what);
  }
}
