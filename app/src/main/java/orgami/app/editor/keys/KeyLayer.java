package orgami.app.editor.keys;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyTable;
import orgami.app.editor.text.Boundaries;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.EditorPreferences.Keymap;

/**
 * The keys of one editor, for as long as it lives. It gives the editor its {@link KeyTable}, and
 * sees the keys, the characters and the text of input methods before the editor does.
 *
 * <p>Who gets a key (plan/UI.md section 8): a key with Command does what it does in macOS text, or
 * goes to the window; no profile takes another one. A key with Control or Option is the profile's
 * if it binds it, and the window's otherwise. To be used on the JavaFX Application Thread.
 */
public final class KeyLayer {
  private final EditorControl editor;
  private final Messages messages;
  private final PromptBar prompt = new PromptBar();
  private final KillRing ring = new KillRing(true);
  private final Map<KeyStroke, EditorAction> bindings = new LinkedHashMap<>();
  private final ReadOnlyObjectWrapper<KeyMode> mode =
      new ReadOnlyObjectWrapper<>(this, "mode", KeyMode.TEXT);
  private final ReadOnlyStringWrapper pending = new ReadOnlyStringWrapper(this, "pending", "");

  private Runnable save = () -> {};
  private Keymap keymap = Keymap.MACOS;
  private Profile profile;

  /** The keys that the editor has now, without the bindings; null to give them again. */
  private Map<KeyStroke, EditorAction> given;

  private boolean givenTyping;

  /** While a command of the profile runs: what changes is its doing, and it is not finished. */
  private boolean running;

  /** After a key that is done with: the character that it types is dropped. */
  private boolean swallowTyped;

  /** After a key of the table, which decides about its character itself. */
  private boolean bound;

  /** Gives an editor the keys of macOS, until {@link #use} is called. */
  public KeyLayer(EditorControl editor, Messages messages) {
    this.editor = editor;
    this.messages = messages;
    profile = profile(keymap);
    editor.addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
    editor.addEventFilter(KeyEvent.KEY_TYPED, this::typed);
    editor.addEventFilter(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, this::composed);
    editor.addEventFilter(
        MouseEvent.MOUSE_PRESSED,
        event -> {
          run(profile::mousePressed);
        });
    editor
        .selectionProperty()
        .subscribe((old, now) -> {
          if (!running) {
            run(() -> profile.selected(now));
          }
        });
    editor.document().addListener(change -> profile.changed(change));
    run(profile::start);
  }

  private Profile profile(Keymap wanted) {
    return switch (wanted) {
      case MACOS -> new MacProfile(this);
      case EMACS -> new EmacsProfile(this);
      case VIM -> new VimProfile(this);
    };
  }

  public EditorControl editor() {
    return editor;
  }

  /** Takes the profile of the preferences, at once. The text and the undo history stay. */
  public void use(Keymap wanted) {
    if (wanted == keymap) {
      return;
    }
    run(() -> {
      profile.stop();
      show("");
      keymap = wanted;
      profile = profile(wanted);
      profile.start();
    });
  }

  public Keymap keymap() {
    return keymap;
  }

  /**
   * Forgets a command that is not complete, a search and the mark; Vim is in its normal mode after
   * it. To be called after another text was loaded.
   */
  public void reset() {
    run(profile::cancel);
  }

  /**
   * Adds a command to the keys of every profile and every mode. If it answers false, the key does
   * what it does in the profile.
   */
  public void bind(KeyStroke stroke, EditorAction action) {
    bindings.put(stroke, action);
    given = null;
    refresh();
  }

  /** What {@code :w} does in Vim, and C-x C-s in Emacs. */
  public void setOnSave(Runnable action) {
    save = action;
  }

  public ReadOnlyObjectProperty<KeyMode> modeProperty() {
    return mode.getReadOnlyProperty();
  }

  public KeyMode mode() {
    return mode.get();
  }

  /** The keys of a command that is not complete, such as {@code 2d}; empty if there is none. */
  public ReadOnlyStringProperty pendingProperty() {
    return pending.getReadOnlyProperty();
  }

  public String pending() {
    return pending.get();
  }

  // For the profiles

  Messages messages() {
    return messages;
  }

  KillRing ring() {
    return ring;
  }

  void save() {
    save.run();
  }

  /** Shows a line under the text: what is being searched, or a message; empty for none. */
  void show(String text) {
    prompt.setText(text);
    editor.setFooter(text.isEmpty() ? null : prompt);
  }

  String shown() {
    return prompt.getText();
  }

  /** Makes a command that brings the editor up to date with the state of the profile. */
  EditorAction action(String id, Runnable command) {
    return new KeyAction(id, () -> run(command));
  }

  private void run(Runnable command) {
    boolean inside = running;
    running = true;
    try {
      command.run();
    } finally {
      running = inside;
    }
    if (!inside) {
      refresh();
    }
  }

  /** Gives the editor the keys of the profile, if they changed, and tells the mode. */
  private void refresh() {
    Map<KeyStroke, EditorAction> keys = profile.keys();
    boolean typing = !profile.takesText();
    if (keys != given || typing != givenTyping) {
      given = keys;
      givenTyping = typing;
      Map<KeyStroke, EditorAction> all = new HashMap<>(keys);
      bindings.forEach(
          (stroke, action) -> all.merge(stroke, action, (own, added) -> new OrElse(added, own)));
      editor.setKeys(new KeyTable(all, typing));
    }
    if (mode.get() != profile.mode()) {
      mode.set(profile.mode());
      // JavaFX has no way to make a screen reader speak; this one it reads with the focus.
      editor.setAccessibleRoleDescription(
          mode.get() == KeyMode.TEXT
              ? null
              : messages.text("editor.mode.description", messages.text(mode.get().message())));
    }
    pending.set(profile.pending());
  }

  private record OrElse(EditorAction first, EditorAction second) implements EditorAction {
    @Override
    public String id() {
      return first.id();
    }

    @Override
    public boolean perform(EditorControl editor) {
      return first.perform(editor) || second.perform(editor);
    }
  }

  // Events

  private void pressed(KeyEvent event) {
    if (event.getCode().isModifierKey()) {
      return;
    }
    KeyStroke stroke = KeyStroke.of(event);
    run(() -> swallowTyped = profile.pressed(stroke));
    bound = !swallowTyped && editor.keys().action(stroke).isPresent();
    if (swallowTyped) {
      event.consume();
    }
  }

  private void typed(KeyEvent event) {
    if (swallowTyped) {
      event.consume();
      return;
    }
    String text = event.getCharacter();
    // As in the editor: Control and Alt together write a character on some keyboards.
    boolean command = event.isMetaDown() || (event.isControlDown() && !event.isAltDown());
    boolean printable = !text.isEmpty() && text.charAt(0) >= ' ' && text.charAt(0) != 0x7f;
    if (profile.takesText() && printable && !command && !bound) {
      take(text);
      event.consume();
    }
  }

  /** A dead key or a composition is a command only once it is committed; it is not displayed. */
  private void composed(InputMethodEvent event) {
    if (profile.takesText()) {
      take(event.getCommitted());
      event.consume();
    }
  }

  private void take(String text) {
    run(() -> takeCharacters(text));
  }

  private void takeCharacters(String text) {
    int at = 0;
    while (at < text.length()) {
      int end = Boundaries.nextCluster(text, at);
      // A command may end the mode that takes characters: the rest is a run of its own.
      if (profile.takesText()) {
        profile.typed(text.substring(at, end));
      }
      at = end;
    }
  }
}
