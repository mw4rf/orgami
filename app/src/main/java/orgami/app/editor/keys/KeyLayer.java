package orgami.app.editor.keys;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.KeyTable;
import orgami.app.editor.text.Boundaries;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.EditorPreferences.Caret;
import orgami.engine.preferences.EditorPreferences.Keymap;
import orgami.engine.preferences.EditorPreferences.SearchCase;

/**
 * The keys of one editor, for as long as it lives. It gives the editor its {@link KeyTable}, and
 * sees the keys, the characters and the text of input methods before the editor does.
 *
 * <p>Who gets a key (plan/UI.md section 8): a key with Command does what it does in macOS text, or
 * goes to the window; no profile takes another one. A key with Control or Option is the profile's
 * if it binds it, and the window's otherwise. Where Control is what Command is on macOS, a profile
 * that has a key with Control goes before the window while the editor has the focus. To be used on
 * the JavaFX Application Thread.
 */
public final class KeyLayer {
  private final EditorControl editor;
  private final OperatingSystem system;
  private final Messages messages;
  private final PromptBar prompt = new PromptBar();
  private final KillRing ring = new KillRing(true);
  private final Map<KeyStroke, EditorAction> bindings = new LinkedHashMap<>();
  private final Map<Keymap, Map<List<String>, EditorAction>> sequences =
      new EnumMap<>(Keymap.class);
  private final ReadOnlyObjectWrapper<KeyMode> mode =
      new ReadOnlyObjectWrapper<>(this, "mode", KeyMode.TEXT);
  private final ReadOnlyStringWrapper pending = new ReadOnlyStringWrapper(this, "pending", "");

  private Runnable save = () -> {};
  private Keymap keymap = Keymap.MACOS;
  private EditorPreferences preferences = EditorPreferences.DEFAULTS;
  private Profile profile;

  /** The keys that the editor has now, without the bindings; null to give them again. */
  private Map<KeyStroke, EditorAction> given;

  private boolean givenTyping;

  /** While a command of the profile runs: what changes is its doing, and it is not finished. */
  private boolean running;

  /** After a key that is done with: the character that it types is dropped. */
  private boolean swallowTyped;

  /**
   * Whether the line under the text is a message of {@link #tell}, which the next key takes away.
   */
  private boolean told;

  /** After a key of the table, which decides about its character itself. */
  private boolean bound;

  /** Gives an editor the text keys of the running system, until {@link #use} is called. */
  public KeyLayer(EditorControl editor, Messages messages) {
    this(editor, messages, OperatingSystem.current());
  }

  /** Gives an editor the text keys of a system, until {@link #use} is called. */
  KeyLayer(EditorControl editor, Messages messages, OperatingSystem system) {
    this.editor = editor;
    this.system = system;
    this.messages = messages;
    profile = profile(keymap);
    editor.addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
    editor.addEventFilter(KeyEvent.KEY_TYPED, this::typed);
    editor.addEventFilter(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, this::composed);
    editor.addEventFilter(
        MouseEvent.MOUSE_PRESSED,
        event -> {
          forgetTold();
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
    editor.setOnHidden((removed, lines) ->
        tell(messages.count(removed ? "editor.hidden.removed" : "editor.hidden.copied", lines)));
    editor.setOnRefused(() -> tell(messages.text("editor.return.refused")));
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

  /** Returns the system whose text keys the editor has. */
  public OperatingSystem system() {
    return system;
  }

  /** Takes what the preferences say of the keys and of the caret, at once. */
  public void follow(EditorPreferences wanted) {
    preferences = wanted;
    ring.setOnClipboard(wanted.killsToClipboard());
    use(wanted.keymap());
    if (keymap != Keymap.VIM) {
      showCaret();
    }
  }

  /** The caret of the preferences. The modes of Vim have their own. */
  void showCaret() {
    editor.setBlockCaret(preferences.caret() == Caret.BLOCK);
  }

  /** Takes a profile, at once. The text and the undo history stay. */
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
   * what was bound to it later, and at last what it does in the profile.
   */
  public void bind(KeyStroke stroke, EditorAction action) {
    bindings.merge(stroke, action, OrElse::new);
    given = null;
    refresh();
  }

  /**
   * Adds a command to several keys of one profile, one after the other: in Emacs after {@code C-c},
   * in the normal mode of Vim after {@code <} or {@code >}. The profile keeps the keys whatever the
   * command answers.
   *
   * @param keys apart by blanks: the character that a key types, {@code C-t} for a letter with
   *     Control, {@code RET} for Enter
   */
  public void bind(Keymap where, String keys, EditorAction action) {
    sequences.computeIfAbsent(where, _ -> new HashMap<>()).put(List.of(keys.split(" ")), action);
  }

  /**
   * Shows a message under the text until the next key or click: why a command was not possible, for
   * instance.
   */
  public void tell(String message) {
    show(message);
    told = true;
  }

  private void forgetTold() {
    if (told) {
      show("");
    }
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

  /** Whether the letter case counts in a search. */
  SearchCase searchCase() {
    return preferences.searchCase();
  }

  KillRing ring() {
    return ring;
  }

  void save() {
    save.run();
  }

  /** Shows a line under the text: what is being searched, or a message; empty for none. */
  void show(String text) {
    told = false;
    prompt.setText(text);
    editor.setFooter(text.isEmpty() ? null : prompt);
  }

  String shown() {
    return prompt.getText();
  }

  /** The command bound to a sequence of keys of the profile that is in use. */
  Optional<EditorAction> bound(List<String> keys) {
    return Optional.ofNullable(sequences.getOrDefault(keymap, Map.of()).get(keys));
  }

  /** Whether some longer sequence of the profile in use starts with these keys. */
  boolean begins(List<String> keys) {
    return sequences.getOrDefault(keymap, Map.of()).keySet().stream()
        .anyMatch(all -> all.size() > keys.size() && all.subList(0, keys.size()).equals(keys));
  }

  /** Whether a command was added to a key. */
  boolean isBound(KeyStroke stroke) {
    return bindings.containsKey(stroke);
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
      editor.setKeys(new KeyTable(system.hasCommandKey() ? all : withOneKey(all), typing));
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

  /**
   * Where Control and the shortcut key are one: the profile has the keys that both have. The events
   * name that key {@link Modifier#SHORTCUT}.
   */
  private static Map<KeyStroke, EditorAction> withOneKey(Map<KeyStroke, EditorAction> keys) {
    Map<KeyStroke, EditorAction> all = new HashMap<>();
    keys.forEach((stroke, action) -> {
      if (!stroke.modifiers().contains(Modifier.CONTROL)) {
        all.putIfAbsent(stroke, action);
      } else {
        all.put(exchange(stroke, Modifier.CONTROL, Modifier.SHORTCUT), action);
      }
    });
    return all;
  }

  private static KeyStroke exchange(KeyStroke stroke, Modifier from, Modifier to) {
    Set<Modifier> modifiers = new HashSet<>(stroke.modifiers());
    if (modifiers.remove(from)) {
      modifiers.add(to);
    }
    return new KeyStroke(stroke.key(), modifiers);
  }

  /** A key as the profile sees it: with Control, if it has that key where Control is Command. */
  private KeyStroke asSeen(KeyStroke stroke) {
    if (system.hasCommandKey()) {
      return stroke;
    }
    KeyStroke control = exchange(stroke, Modifier.SHORTCUT, Modifier.CONTROL);
    // With Alt it is the key AltGr of many keyboards, which writes a character.
    boolean own = stroke.modifiers().contains(Modifier.ALT) || profile.takesControl(control);
    return own ? control : stroke;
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
    if (event.getTarget() != editor) {
      // For a button in the head of a page.
      return;
    }
    KeyStroke stroke = KeyStroke.of(event);
    // Where Control is the key of the shortcuts, it is one only if the profile leaves it.
    boolean shortcut = asSeen(stroke).modifiers().contains(Modifier.SHORTCUT);
    if (editor.isComposing() && !shortcut && !event.getCode().isModifierKey()) {
      // The key is for what is composed: the start of a command of several keys would end that.
      swallowTyped = false;
      bound = false;
      if (event.getCode() != KeyCode.ESCAPE) {
        event.consume();
      }
      return;
    }
    if (event.getCode().isModifierKey()) {
      return;
    }
    forgetTold();
    run(() -> swallowTyped = profile.pressed(asSeen(stroke)));
    bound = !swallowTyped && editor.keys().action(stroke).isPresent();
    if (swallowTyped) {
      event.consume();
    }
  }

  private void typed(KeyEvent event) {
    if (event.getTarget() != editor) {
      return;
    }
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
