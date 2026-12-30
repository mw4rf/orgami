package orgami.app.testing;

import java.util.Set;
import javafx.event.EventType;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.platform.OperatingSystem;

/**
 * The keys of the system that runs the tests, for a test that makes the events of a window itself.
 * What the keys do on the other systems is for the tests that take a system as a value.
 */
public final class HostKeys {
  /** Whether the shortcuts go with Command; elsewhere they go with Control. */
  public static final boolean COMMAND = OperatingSystem.current().hasCommandKey();

  private HostKeys() {}

  /** Makes the event of a key as the system sends it. */
  public static KeyEvent event(
      EventType<KeyEvent> type, String character, KeyCode code, Set<Modifier> held) {
    boolean shortcut = held.contains(Modifier.SHORTCUT);
    return new KeyEvent(
        type,
        character,
        "",
        code,
        held.contains(Modifier.SHIFT),
        held.contains(Modifier.CONTROL) || shortcut && !COMMAND,
        held.contains(Modifier.ALT),
        shortcut && COMMAND);
  }

  /**
   * Returns the names of the keys for a command of Org: on a Mac some need Control besides Option
   * ({@code C-M-Left}), which goes by words there; elsewhere Alt is enough.
   */
  public static String ofOrg(String keys) {
    return COMMAND ? keys : keys.replace("C-M-", "M-");
  }

  /** Returns the names of the keys that go by words and by lines, given those of a Mac. */
  public static String ofText(String keys) {
    return COMMAND ? keys : keys.replaceAll("(?<!C-)M-(S-)?(Left|Right|Up|Down)", "D-$1$2");
  }
}
