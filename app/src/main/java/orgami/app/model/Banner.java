package orgami.app.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.app.write.Concern;

/**
 * Something that the window tells the user above its panes, and that stays there until the user has
 * read it.
 *
 * @param subject what it is about: a later one about the same takes its place
 * @param about the entry that it is about and what was asked for it, as the title only has the
 *     file; may be empty
 * @param text may be empty
 * @param actions what the user can do about it
 */
public record Banner(
    Tone tone, Subject subject, String title, String about, String text, List<Action> actions) {
  public Banner {
    Objects.requireNonNull(subject);
    actions = List.copyOf(actions);
  }

  public Banner(Tone tone, Subject subject, String title, String text, List<Action> actions) {
    this(tone, subject, title, "", text, actions);
  }

  /** How it looks, whether it goes by itself, and what gives way to what: the first to the last. */
  public enum Tone {
    /** Something waits for the user, who has asked to be told. */
    REMINDER,
    /** Goes after a few seconds. */
    INFORMATION,
    /** Something was done, and something about it must be known. */
    WARNING,
    /** Whether something was done is not certain, or only a part of it was. */
    UNCONFIRMED,
    /** What was asked for was not done. */
    REFUSAL;

    /** Whether it waits for a place instead of being dropped: the user must see it. */
    public boolean isKept() {
      return this == UNCONFIRMED || this == REFUSAL;
    }
  }

  /**
   * What a banner is about. A title says it to the user, and two may be alike.
   *
   * @param file the file that was to change; when it does change, a refusal about it goes
   * @param detail what tells two of a kind and a file apart; may be empty
   * @param concern the operation and the entries that were asked for
   */
  public record Subject(Kind kind, Optional<Path> file, String detail, Concern concern) {
    /** Which part of the application speaks. */
    public enum Kind {
      WRITE,
      REHEARSAL,
      NOTE,
      SEVERAL_ENTRIES,
      MOVE,
      CLOCK,
      CAPTURE,
      PROBLEMS,
      SYNC,
      CALENDAR,
      REPORT,
      REMINDERS
    }

    public Subject(Kind kind, Optional<Path> file, String detail) {
      this(kind, file, detail, Concern.ofFile(""));
    }

    public static Subject of(Kind kind) {
      return new Subject(kind, Optional.empty(), "");
    }

    public static Subject of(Kind kind, Path file) {
      return new Subject(kind, Optional.of(file), "");
    }

    /**
     * Returns the subject of a change of a file that was not made, or not for certain. Two for
     * different reasons, operations or entries are two: the first would be lost.
     */
    public static Subject ofReason(Path file, String reason, Concern concern) {
      return new Subject(Kind.WRITE, Optional.of(file), reason, concern);
    }

    /** Describes the kind only. */
    @Override
    public String toString() {
      return "Subject[" + kind + "]";
    }
  }

  /** A button. The banner goes when it is pressed. */
  public record Action(String name, Runnable run) {}

  /** Describes the kind only. */
  @Override
  public String toString() {
    return "Banner[" + tone + ", actions=" + actions.size() + "]";
  }
}
