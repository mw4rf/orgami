package orgami.app.controls;

import javafx.css.PseudoClass;
import javafx.scene.layout.Region;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;

/**
 * The sign of a reminder of the system, wherever one is shown: a circle in the colour of its list,
 * hollow until the reminder is done, then filled. It is no box, and the mouse goes through it: a
 * reminder is only looked at. What is beside it says the same to a screen reader.
 */
public final class ReminderMark extends Region {
  /** Its width and its height. */
  public static final double SIZE = 10;

  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");

  public ReminderMark() {
    getStyleClass().add("reminder-mark");
    setMouseTransparent(true);
    setMinSize(SIZE, SIZE);
    setPrefSize(SIZE, SIZE);
    setMaxSize(SIZE, SIZE);
    // JavaFX warns of a colour that is looked up and not found.
    Tint.NEUTRAL.apply(this);
  }

  /** Becomes the sign of a reminder. */
  public void show(SystemReminder reminder) {
    tint(reminder).apply(this);
    pseudoClassStateChanged(DONE, reminder.done());
  }

  /** Returns the colour of the list of a reminder, or that of what has none. */
  public static Tint tint(SystemReminder reminder) {
    return Tint.of(reminder.color(), Tint.NEUTRAL);
  }
}
