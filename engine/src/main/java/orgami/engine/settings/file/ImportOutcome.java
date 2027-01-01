package orgami.engine.settings.file;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;

/**
 * What an import has written, and where it stopped if it did. It holds counts and the names of the
 * steps, never a path, the name of a palette or a text.
 *
 * @param written the steps that were made, in their order; the last may be one that was made in
 *     part, and is then also that of {@link #stop}
 */
public record ImportOutcome(List<Written> written, Optional<Stop> stop) {
  public ImportOutcome {
    written = List.copyOf(written);
    Objects.requireNonNull(stop);
  }

  /** The steps of an import, in their order. */
  public enum Step {
    /** The settings in force are kept. */
    FORMER("imports/<instant>.toml"),
    PALETTES("themes/<name>.css"),
    STYLESHEET("<name>.css"),
    PREFERENCES("preferences.toml"),
    PINNED("places.toml"),
    ARRANGEMENT("state.toml");

    private final String place;

    Step(String place) {
      this.place = place;
    }

    /** Returns what it writes, as the documents of orgami name it. */
    public String place() {
      return place;
    }
  }

  /**
   * A step that was made.
   *
   * @param count how many palettes, pinned files or values of the arrangement are now those of the
   *     import, a palette that was the same before included; 1 for any other step
   */
  public record Written(Step step, int count) {
    public Written {
      Objects.requireNonNull(step);
    }
  }

  /** Why an import stopped. */
  public enum Reason {
    /** A folder of another system has no place here yet: {@link ImportPlan#mustChoose}. */
    FOLDER_TO_CHOOSE(Kind.SETTINGS_FOLDER_TO_CHOOSE),
    /** The preferences of this computer have errors, and are never overwritten. */
    PREFERENCES_HERE_HAVE_ERRORS(Kind.SETTINGS_HERE_HAVE_ERRORS),
    /** The settings in force cannot be read. */
    UNREADABLE_HERE(Kind.SETTINGS_HERE_UNREADABLE),
    /** The settings in force are larger than a settings file may be. */
    TOO_LARGE_HERE(Kind.SETTINGS_HERE_TOO_LARGE),
    /** The preferences are not those that the plan was made for. */
    CHANGED_BY_ANOTHER(Kind.SETTINGS_CHANGED),
    /** The copy of the settings in force would not hold a file that would be replaced. */
    WOULD_BE_LOST(Kind.SETTINGS_WOULD_BE_LOST),
    NOT_WRITTEN(Kind.SETTINGS_NOT_WRITTEN);

    private final Kind kind;

    Reason(Kind kind) {
      this.kind = kind;
    }

    /** Returns the reason in words, which quote nothing. */
    public Phrase phrase() {
      return Phrase.of(kind);
    }
  }

  /**
   * Where an import stopped; nothing of the later steps was written.
   *
   * @param at the step that was not made, or not as a whole
   */
  public record Stop(Step at, Reason reason) {
    public Stop {
      Objects.requireNonNull(at);
      Objects.requireNonNull(reason);
    }
  }

  /** Tells whether everything of the plan was written. */
  public boolean isComplete() {
    return stop.isEmpty();
  }

  /** Tells whether anything but the copy of the settings in force was written. */
  public boolean hasChanged() {
    return written.stream().anyMatch(one -> one.step() != Step.FORMER);
  }
}
