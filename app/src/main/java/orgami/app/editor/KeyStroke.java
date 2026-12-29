package orgami.app.editor;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/** A key and the modifiers held with it. */
public record KeyStroke(KeyCode key, Set<Modifier> modifiers) {
  /** Modifiers by role: a key is only one of them on a system. */
  public enum Modifier {
    SHIFT,
    ALT,
    /** Command on macOS, Control on the systems without that key. */
    SHORTCUT,
    /** Control, where it is not {@link #SHORTCUT}. */
    CONTROL,
    /** Command or Windows, where it is not {@link #SHORTCUT}. */
    META
  }

  private static final boolean SHORTCUT_IS_META =
      new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, true)
          .isShortcutDown();

  public KeyStroke {
    modifiers = Set.copyOf(modifiers);
  }

  public static KeyStroke of(KeyCode key, Modifier... modifiers) {
    return new KeyStroke(key, Set.copyOf(List.of(modifiers)));
  }

  public static KeyStroke of(KeyEvent event) {
    Set<Modifier> held = EnumSet.noneOf(Modifier.class);
    if (event.isShiftDown()) {
      held.add(Modifier.SHIFT);
    }
    if (event.isAltDown()) {
      held.add(Modifier.ALT);
    }
    if (event.isControlDown()) {
      held.add(SHORTCUT_IS_META ? Modifier.CONTROL : Modifier.SHORTCUT);
    }
    if (event.isMetaDown()) {
      held.add(SHORTCUT_IS_META ? Modifier.SHORTCUT : Modifier.META);
    }
    return new KeyStroke(event.getCode(), held);
  }
}
