package orgami.app.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Something that the window tells the user above its panes, and that stays there until the user has
 * read it.
 *
 * @param text may be empty
 * @param file what it is about; a later good news about the same file makes it go
 * @param actions what the user can do about it
 */
public record Banner(
    Tone tone, String title, String text, Optional<Path> file, List<Action> actions) {
  public Banner {
    actions = List.copyOf(actions);
  }

  /** How it looks, and whether it goes by itself. */
  public enum Tone {
    /** Goes after a few seconds. */
    INFORMATION,
    /** Something waits for the user, who has asked to be told. */
    REMINDER,
    /** Something was done, and something about it must be known. */
    WARNING,
    /** What was asked for was not done. */
    REFUSAL
  }

  /** A button. The banner goes when it is pressed. */
  public record Action(String name, Runnable run) {}

  /** Describes the kind only. */
  @Override
  public String toString() {
    return "Banner[" + tone + ", actions=" + actions.size() + "]";
  }
}
