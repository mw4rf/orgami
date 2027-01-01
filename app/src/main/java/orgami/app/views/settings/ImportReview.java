package orgami.app.views.settings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;
import orgami.app.views.preferences.SettingTitles;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.ImportPlan.Place;
import orgami.engine.settings.file.SettingsChange;
import orgami.engine.settings.file.SettingsPart;

/**
 * What an import of settings would change, before anything does: where the file comes from, its
 * parts, each to be taken or left, and the folders that are not on this computer, each to be
 * pointed to its place. Each answer of the user is asked about again, and what is shown is what is
 * known of the last one; until then nothing can be imported. Enter imports, Escape changes nothing.
 */
public final class ImportReview extends VBox {
  /** What the window does for it, on the JavaFX Application Thread. */
  public interface Host {
    /**
     * Finds out what an import would change.
     *
     * @param roots the new places of folders, by their paths as the file has them
     * @param answer may be called late, or never
     */
    void plan(
        Set<SettingsPart> choice, Map<String, String> roots, Consumer<ImportPlan.Result> answer);

    /** Asks for a folder; nothing is told if the user gives up. */
    void chooseFolder(String title, Consumer<Path> chosen);

    /** Says which settings change, by their titles. */
    List<SettingTitles.Group<SettingsChange>> named(List<SettingsChange> changes);

    /** Imports, then closes the sheet. */
    void carryOut(ImportPlan plan);

    /** Closes the sheet, and says why the file cannot be imported. */
    void refuse(ImportPlan.Refused why);

    /** Closes the sheet. */
    void cancel();
  }

  /** Where the folders of the workspace are in the preferences. */
  private static final PreferencePath ROOTS = PreferencePath.of("workspace", "roots");

  /** Of the arrow of a fold, in degrees. */
  private static final double OPEN = 90;

  /** A part of the file: a box, and what taking it does. */
  private static final class Part extends VBox {
    private final CheckBox box;
    private final VBox details = new VBox();
    private final Label detail = label("", "sheet-text");

    Part(String name) {
      box = new CheckBox(name);
      box.setSelected(true);
      box.setWrapText(true);
      details.getStyleClass().add("settings-details");
      details.getChildren().add(detail);
      getStyleClass().add("settings-part");
      getChildren().addAll(box, details);
    }

    void say(String text) {
      detail.setText(text);
      box.setAccessibleHelp(text);
    }
  }

  /** A line that unfolds others, which are made once they are in sight. */
  private static final class Fold extends VBox {
    private final ToggleButton button = new ToggleButton();
    private final VBox lines = new VBox();
    private Supplier<List<Node>> content = List::of;

    Fold() {
      Node arrow = Icon.FORWARD.node();
      button.setGraphic(arrow);
      button.getStyleClass().addAll("quiet-button", "settings-fold");
      button
          .selectedProperty()
          .addListener((_, _, open) -> {
            arrow.setRotate(open ? OPEN : 0);
            fill();
          });
      lines.getStyleClass().add("settings-lines");
      lines.managedProperty().bind(lines.visibleProperty());
      lines.visibleProperty().bind(button.selectedProperty());
      getChildren().addAll(button, lines);
      visible(this, false);
    }

    void show(String text, Supplier<List<Node>> made) {
      button.setText(text);
      content = made;
      fill();
      visible(this, true);
    }

    private void fill() {
      lines.getChildren().setAll(button.isSelected() ? content.get() : List.of());
    }
  }

  private final Messages messages;
  private final SettingsTexts texts;
  private final Host host;
  private final Map<SettingsPart, Part> parts = new EnumMap<>(SettingsPart.class);
  private final Fold changes = new Fold();
  private final VBox folders = new VBox();
  private final VBox folderRows = new VBox();
  private final Fold others = new Fold();
  private final Label later = label("", "sheet-text");
  private final SheetScroll scroll;
  private final Button accept;
  private final Button cancel;

  /** The folders that were not here at some moment, as the file has them: their lines stay. */
  private final Set<String> missing = new LinkedHashSet<>();

  /** Where the user has said that they are. */
  private final Map<String, String> places = new LinkedHashMap<>();

  private ImportPlan plan;

  /** The number of the last question; an answer to another one is of no interest any more. */
  private int question;

  private boolean waiting;

  /** Whether it was answered: nothing that comes later counts. */
  private boolean done;

  /**
   * @param first the plan with every part of the file
   */
  public ImportReview(Messages messages, SettingsTexts texts, ImportPlan first, Host host) {
    this.messages = messages;
    this.texts = texts;
    this.host = host;
    getStyleClass().addAll("sheet", "settings-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    setMinHeight(0);
    getChildren().add(label(messages.text("settings.review.title"), "sheet-title"));
    texts.origin(first.head()).ifPresent(text -> getChildren().add(label(text, "sheet-text")));
    if (first.unknown() > 0) {
      getChildren().add(label(messages.count("settings.unknown", first.unknown()), "sheet-text"));
    }

    VBox content = new VBox();
    content.getStyleClass().add("settings-review");
    for (SettingsPart kind : SettingsPart.values()) {
      if (first.parts().contains(kind)) {
        Part part = new Part(messages.text("settings.part." + kind.word()));
        part.box.setOnAction(_ -> ask());
        parts.put(kind, part);
        content.getChildren().add(part);
      }
    }
    if (parts.containsKey(SettingsPart.PREFERENCES)) {
      parts.get(SettingsPart.PREFERENCES).details.getChildren().add(changes);
    }
    folderRows.getStyleClass().add("settings-folders");
    folders.getStyleClass().add("settings-part");
    folders
        .getChildren()
        .addAll(label(messages.text("settings.folders"), "settings-heading"), folderRows);
    content.getChildren().addAll(folders, others, later);
    scroll = new SheetScroll(content);

    accept = new Button(messages.text("settings.import"));
    accept.getStyleClass().add("primary-button");
    accept.setOnAction(_ -> accept());
    cancel = new Button(messages.text("settings.cancel"));
    cancel.setOnAction(_ -> cancel());
    FlowPane actions = new FlowPane(accept, cancel);
    actions.getStyleClass().add("sheet-actions");
    actions.setMinHeight(USE_PREF_SIZE);
    getChildren().addAll(scroll, actions);
    addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    show(first);
  }

  @Override
  public void requestFocus() {
    if (!accept.isDisabled()) {
      accept.requestFocus();
    } else {
      // What is missing is a folder, as a rule. What scrolls is in the scene once it has its skin.
      applyCss();
      folderRows.getChildren().stream()
          .findFirst()
          .<Node>map(row -> ((FolderRow) row).choose)
          .orElse(cancel)
          .requestFocus();
    }
  }

  private void keyPressed(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE) {
      event.consume();
      cancel();
    } else if (event.getCode() == KeyCode.ENTER) {
      // With a modifier it is a shortcut of the window, pressed once too often.
      event.consume();
      if (event.isShortcutDown()) {
        return;
      }
      Node focused = getScene().getFocusOwner();
      if (focused instanceof ButtonBase button && !(button instanceof CheckBox)) {
        button.fire();
      } else {
        accept();
      }
    }
  }

  private void cancel() {
    if (!done) {
      done = true;
      host.cancel();
    }
  }

  private void accept() {
    if (done || !isReady()) {
      return;
    }
    done = true;
    // Until the end is told, which may be a moment: nothing can be changed or asked twice.
    scroll.setDisable(true);
    accept.setDisable(true);
    cancel.setDisable(true);
    host.carryOut(plan);
  }

  // --- Questions and answers ------------------------------------------------------

  private void ask() {
    int asked = ++question;
    waiting = true;
    follow();
    Set<SettingsPart> choice = EnumSet.noneOf(SettingsPart.class);
    parts.forEach((kind, part) -> {
      if (part.box.isSelected()) {
        choice.add(kind);
      }
    });
    host.plan(
        choice,
        Map.copyOf(places),
        answer -> {
          if (done || asked != question) {
            return;
          }
          waiting = false;
          switch (answer) {
            case ImportPlan.Planned(ImportPlan now) -> show(now);
            case ImportPlan.Refused why -> {
              done = true;
              host.refuse(why);
            }
          }
        });
  }

  /** Whether the plan that is shown can be carried out, and does anything. */
  private boolean isReady() {
    // The copy of the former settings is always there.
    return !waiting && plan.isReady() && plan.writes().size() > 1;
  }

  private void follow() {
    accept.setDisable(!isReady());
  }

  private void show(ImportPlan now) {
    plan = now;
    // What a part would do is known while it is chosen; else it stays as it was said last.
    for (SettingsPart kind : now.chosen()) {
      Part part = parts.get(kind);
      switch (kind) {
        case PREFERENCES -> showChanges(part, now);
        case PALETTES -> part.say(texts.palettes(now));
        case STYLESHEET -> part.say(texts.stylesheet(now));
        case PINNED -> part.say(texts.pinned(now));
        case ARRANGEMENT -> part.say(messages.text("settings.arrangement"));
      }
    }
    showFolders(now);
    showOthers(now);
    String next = texts.atNextStart(now.atNextStart());
    later.setText(next);
    visible(later, !next.isEmpty());
    follow();
  }

  private void showChanges(Part part, ImportPlan now) {
    String text = texts.changes(now);
    List<SettingsChange> all = now.changes();
    part.say(text);
    // The line of the fold says it, if there is something to unfold.
    visible(part.detail, all.isEmpty());
    if (all.isEmpty()) {
      visible(changes, false);
    } else {
      changes.show(text, () -> lines(host.named(all)));
    }
  }

  private List<Node> lines(List<SettingTitles.Group<SettingsChange>> groups) {
    List<Node> lines = new ArrayList<>();
    for (SettingTitles.Group<SettingsChange> group : groups) {
      String title = group.title().orElseGet(() -> messages.text("settings.change.other"));
      lines.add(label(title, "settings-category"));
      for (SettingTitles.Named<SettingsChange> change : group.items()) {
        Label name = label(change.name(), "sheet-question");
        name.setMaxWidth(Double.MAX_VALUE);
        name.setTooltip(new Tooltip(change.item().key().toString()));
        HBox.setHgrow(name, Priority.ALWAYS);
        String kind = change.item().kind().name().toLowerCase(Locale.ROOT);
        Label how = label(messages.text("settings.change." + kind), "sheet-text");
        how.setMinWidth(USE_PREF_SIZE);
        HBox line = new HBox(name, how);
        line.getStyleClass().add("settings-line");
        lines.add(line);
      }
    }
    return lines;
  }

  // --- Folders ----------------------------------------------------------------------

  private void showFolders(ImportPlan now) {
    missing.addAll(now.mustChoose());
    now.missingRoots().forEach(place -> missing.add(place.written()));
    Node focused = getScene() == null ? null : getScene().getFocusOwner();
    Optional<String> kept =
        folderRows.getChildren().stream()
            .map(FolderRow.class::cast)
            .filter(row -> row.choose == focused)
            .map(row -> row.written)
            .findFirst();
    folderRows
        .getChildren()
        .setAll(missing.stream().map(written -> new FolderRow(written, now)).toList());
    // The paths of the pinned files follow the folders too.
    visible(
        folders,
        !missing.isEmpty()
            && (now.chosen().contains(SettingsPart.PREFERENCES)
                || now.chosen().contains(SettingsPart.PINNED)));
    kept.ifPresent(written ->
        folderRows.getChildren().stream()
            .map(FolderRow.class::cast)
            .filter(row -> row.written.equals(written))
            .forEach(row -> row.choose.requestFocus()));
  }

  /** A folder of the workspace, where it is here, and what points to another place. */
  private final class FolderRow extends HBox {
    private final String written;
    private final Button choose = new Button(messages.text("settings.folder.choose"));

    FolderRow(String written, ImportPlan now) {
      this.written = written;
      Optional<Place> place =
          now.places().stream()
              .filter(one -> one.key().equals(Optional.of(ROOTS)))
              .filter(one -> one.written().equals(written))
              .findFirst();
      boolean must = now.mustChoose().contains(written);
      boolean here = place.map(Place::here).orElse(places.containsKey(written));
      String state =
          must
              ? messages.text("settings.folder.must")
              : here
                  ? messages.text(
                      "settings.folder.now", place.map(Place::now).orElse(places.get(written)))
                  : messages.text("settings.folder.missing");
      VBox words =
          new VBox(
              label(written, "sheet-question"),
              label(state, here ? "sheet-text" : "settings-missing"));
      HBox.setHgrow(words, Priority.ALWAYS);
      choose.setMinWidth(USE_PREF_SIZE);
      choose.setAccessibleText(messages.text("settings.folder.choose.spoken", written));
      choose.setAccessibleHelp(state);
      choose.setOnAction(
          _ -> host.chooseFolder(messages.text("settings.folder.title", written), this::chosen));
      getStyleClass().add("settings-folder");
      getChildren().addAll(words, choose);
    }

    private void chosen(Path folder) {
      if (!done) {
        places.put(written, folder.toString());
        ask();
      }
    }
  }

  private void showOthers(ImportPlan now) {
    List<String> paths =
        now.places().stream()
            .filter(place -> !place.here() && !place.key().equals(Optional.of(ROOTS)))
            .map(Place::written)
            .distinct()
            .toList();
    if (paths.isEmpty()) {
      visible(others, false);
    } else {
      others.show(
          messages.count("settings.others", paths.size()),
          () -> paths.stream().<Node>map(path -> label(path, "sheet-text")).toList());
    }
  }

  // --- Making ---------------------------------------------------------------------------

  static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  private static void visible(Node node, boolean visible) {
    node.setVisible(visible);
    node.setManaged(visible);
  }
}
