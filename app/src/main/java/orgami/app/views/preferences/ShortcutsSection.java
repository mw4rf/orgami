package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.Commands.ShortcutProblem;
import orgami.app.command.Shortcuts;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.platform.OperatingSystem;
import orgami.app.session.EditOutcome;
import orgami.app.theme.Icon;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesChange;

/**
 * The shortcut of every command, to be replaced by pressing other keys. Which shortcut a command
 * has is asked of a registry made from the file, so that this list and the menus agree. Keys that
 * another command has are not taken from it without a word: the user is told, and may insist.
 */
final class ShortcutsSection implements Section {
  /** The commands of the application, each with a key of its own. */
  record Commanded() implements Part {
    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      return new ShortcutsSection(context);
    }

    @Override
    public Stream<Entry> entries(Host host, String table) {
      return Stream.of(CommandId.values())
          .map(id ->
              new Entry(
                  SHORTCUTS.key(id.action()).toString(),
                  Optional.empty(),
                  id.messageKey(host.system()),
                  HINT,
                  List.of(),
                  true));
    }
  }

  private static final String HINT = "preferences.shortcuts.hint";
  private static final PreferencePath SHORTCUTS = PreferencePath.of("shortcuts");

  /** The line of a command. */
  private final class Row {
    private final CommandId id;
    private final ShortcutButton keys;
    private final Button reset = new Button(null, Icon.RESET.node());
    private final Label message = new Label();
    private final Button take = new Button(messages.text("preferences.shortcuts.take"));
    private final HBox note = new HBox(message, take);
    private final VBox node = new VBox();

    /** What the user has just asked for in vain; empty when the file has the word. */
    private Optional<String> refusal = Optional.empty();

    /** The keys that another command has and that the user may take from it. */
    private Optional<String> wanted = Optional.empty();

    Row(CommandId id) {
      this.id = id;
      String title = messages.text(id.messageKey(system));
      keys =
          new ShortcutButton(messages, title, text -> choose(this, text), () -> noShortcut(this));
      reset.getStyleClass().add("icon-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      reset.setMinHeight(Button.USE_PREF_SIZE);
      reset.setTooltip(new Tooltip(messages.text("preferences.reset")));
      reset.setAccessibleText(messages.text("preferences.reset.field", title));
      reset.setOnAction(_ -> {
        // The button goes with the value.
        keys.requestFocus();
        write(this, List.of(new PreferencesChange.Remove(path())));
      });
      take.setOnAction(_ -> wanted.ifPresent(text -> take(this, text)));
      take.managedProperty().bind(take.visibleProperty());
      message.getStyleClass().add("preference-message");
      message.setWrapText(true);
      note.getStyleClass().add("preference-note");
      note.managedProperty().bind(note.visibleProperty());
      Label name = new Label(title);
      name.setLabelFor(keys);
      name.setWrapText(true);
      name.setMinWidth(0);
      name.setMaxWidth(Double.MAX_VALUE);
      name.setTooltip(new Tooltip(messages.text("preferences.key", path())));
      HBox.setHgrow(name, Priority.ALWAYS);
      keys.setMinWidth(Region.USE_PREF_SIZE);
      HBox line = new HBox(name, keys, reset);
      line.getStyleClass().add("shortcut-line");
      node.getChildren().setAll(line, note);
      node.getStyleClass().add("shortcut-row");
    }

    PreferencePath path() {
      return SHORTCUTS.key(id.action());
    }

    void say(Optional<String> problem) {
      Optional<String> text = refusal.or(() -> problem);
      message.setText(text.orElse(""));
      take.setVisible(wanted.isPresent());
      note.setVisible(text.isPresent());
      keys.setAccessibleHelp(text.orElse(""));
    }
  }

  private final OperatingSystem system = OperatingSystem.current();
  private final Context context;
  private final Messages messages;
  private final Map<CommandId, Row> rows = new EnumMap<>(CommandId.class);
  private final Label hint;
  private final VBox unknown = new VBox();
  private final VBox box = new VBox();
  private Commands registry;

  ShortcutsSection(Context context) {
    this.context = context;
    this.messages = context.messages();
    hint = new Label(messages.text(HINT));
    hint.getStyleClass().add("preference-hint");
    hint.setWrapText(true);
    VBox lines = new VBox();
    for (CommandId id : CommandId.values()) {
      Row row = new Row(id);
      rows.put(id, row);
      lines.getChildren().add(row.node);
    }
    unknown.getStyleClass().add("preference-item");
    box.getStyleClass().add("preference-items");
    box.getChildren().setAll(hint, unknown, lines);
    refresh();
  }

  @Override
  public Node node() {
    return box;
  }

  @Override
  public void close() {}

  @Override
  public boolean filter(boolean changedOnly) {
    boolean any = !unknown.getChildren().isEmpty();
    for (Row row : rows.values()) {
      boolean shown = !changedOnly || context.store().isSet(row.path()) || row.refusal.isPresent();
      Section.show(row.node, shown);
      any |= shown;
    }
    Section.show(hint, !changedOnly);
    Section.show(box, any);
    return any;
  }

  @Override
  public Optional<Spot> spot(Setting setting) {
    return rows.values().stream()
        .filter(row -> setting.isAt(row.path()))
        .findFirst()
        .map(row -> new Spot(row.node, row.keys));
  }

  @Override
  public void refresh() {
    Map<String, String> written =
        context.store().document().value(SHORTCUTS).orElse(Map.of()) instanceof Map<?, ?> table
            ? table.entrySet().stream()
                .collect(
                    Collectors.toMap(
                        entry -> entry.getKey().toString(),
                        entry -> entry.getValue().toString(),
                        (a, _) -> a,
                        LinkedHashMap::new))
            : Map.of();
    registry = new Commands(messages, written, system);
    Map<String, ShortcutProblem.Kind> problems =
        registry.problems().stream()
            .collect(Collectors.toMap(ShortcutProblem::action, ShortcutProblem::kind));
    for (Row row : rows.values()) {
      String action = row.id.action();
      row.keys.show(registry.get(row.id).shortcut());
      row.reset.setVisible(written.containsKey(action));
      row.say(
          Optional.ofNullable(problems.get(action))
              .map(kind ->
                  kind == ShortcutProblem.Kind.CONFLICT
                      ? messages.text(
                          "preferences.shortcuts.conflict",
                          written.get(action),
                          Shortcuts.parse(written.get(action))
                              .flatMap(keys -> owner(keys, row.id))
                              .map(owner -> messages.text(owner.messageKey(system)))
                              .orElse(""))
                      : messages.text("preferences.shortcuts.invalid", written.get(action))));
    }
    List<Node> lines = new ArrayList<>();
    for (String action : written.keySet()) {
      if (problems.get(action) == ShortcutProblem.Kind.UNKNOWN_ACTION) {
        lines.add(unknownLine(action));
      }
    }
    unknown.getChildren().setAll(lines);
    unknown.setVisible(!lines.isEmpty());
    unknown.setManaged(!lines.isEmpty());
  }

  private Node unknownLine(String action) {
    Label name = new Label(messages.text("preferences.shortcuts.unknown", action));
    name.getStyleClass().add("preference-message");
    name.setWrapText(true);
    Button remove = new Button(messages.text("preferences.list.remove"));
    remove.setOnAction(
        _ -> write(null, List.of(new PreferencesChange.Remove(SHORTCUTS.key(action)))));
    HBox line = new HBox(name, remove);
    line.getStyleClass().add("preference-note");
    return line;
  }

  private Optional<CommandId> owner(KeyCombination keys, CommandId except) {
    return registry.all().stream()
        .filter(command -> command.id() != except)
        .filter(command -> command.shortcut().filter(keys::equals).isPresent())
        .map(Command::id)
        .findFirst();
  }

  // --- What the user asks for ------------------------------------------------

  /**
   * @param text empty for no shortcut
   */
  private void choose(Row row, String text) {
    Optional<CommandId> owner = Shortcuts.parse(text).flatMap(keys -> owner(keys, row.id));
    if (owner.isPresent()) {
      row.wanted = Optional.of(text);
      row.refusal =
          Optional.of(
              messages.text(
                  "preferences.shortcuts.taken",
                  messages.text(owner.get().messageKey(system)),
                  Shortcuts.parse(text).orElseThrow().getDisplayText()));
      refresh();
      return;
    }
    write(row, change(row, text));
  }

  private List<PreferencesChange> change(Row row, String text) {
    boolean set = context.store().isSet(row.path());
    if (text.equals(row.id.defaultShortcut(system))) {
      return set ? List.of(new PreferencesChange.Remove(row.path())) : List.of();
    }
    return List.of(new PreferencesChange.Set(row.path(), text));
  }

  private void noShortcut(Row row) {
    row.wanted = Optional.empty();
    row.refusal = Optional.of(messages.text("preferences.shortcuts.no-modifier"));
    refresh();
  }

  /** Gives keys to a command and leaves the one that had them without any. */
  private void take(Row row, String text) {
    Stream<PreferencesChange> before =
        Shortcuts.parse(text).flatMap(keys -> owner(keys, row.id)).map(rows::get).stream()
            .map(owner -> new PreferencesChange.Set(owner.path(), ""));
    write(row, Stream.concat(before, change(row, text).stream()).toList());
  }

  /**
   * @param row null for what is about no command
   */
  private void write(Row row, List<PreferencesChange> changes) {
    if (row != null) {
      row.wanted = Optional.empty();
      row.refusal = Optional.empty();
    }
    if (changes.isEmpty()) {
      refresh();
      return;
    }
    context
        .store()
        .submit(
            changes,
            outcome -> {
              Optional<String> reason =
                  switch (outcome) {
                    case EditOutcome.Written _ -> Optional.empty();
                    case EditOutcome.Failed(Phrase cause) ->
                        Optional.of(Phrases.text(cause, messages));
                    case EditOutcome.Refused(Phrase cause, List<PreferenceProblem> problems) ->
                        Optional.of(
                            Phrases.text(
                                problems.isEmpty() ? cause : problems.getFirst().what(), messages));
                    case EditOutcome.Outdated _ -> {
                      context.notice().accept(messages.text("preferences.outdated"));
                      context.reload().run();
                      yield Optional.empty();
                    }
                  };
              Optional<String> text =
                  reason.map(cause -> messages.text("preferences.not-saved", cause));
              if (row != null) {
                row.refusal = text;
              } else {
                text.ifPresent(context.notice());
              }
              refresh();
            });
  }

  // --- For the tests ---------------------------------------------------------

  ShortcutButton button(CommandId id) {
    return Objects.requireNonNull(rows.get(id)).keys;
  }

  String message(CommandId id) {
    return rows.get(id).message.getText();
  }

  Button takeButton(CommandId id) {
    return rows.get(id).take;
  }

  Button resetButton(CommandId id) {
    return rows.get(id).reset;
  }

  VBox unknown() {
    return unknown;
  }
}
