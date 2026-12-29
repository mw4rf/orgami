package orgami.app.note;

import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.editor.EditorControl;
import orgami.app.editor.keys.KeyLayer;
import orgami.app.editor.keys.ModeIndicator;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.session.SessionState;
import orgami.app.views.OutlinePage;
import orgami.app.views.ReadOnlyTexts;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.store.FileSnapshot;

/**
 * The page where the text of a {@link Passage} is edited: what it is, its buttons and the text. The
 * application knows the editor by this class only. It writes nothing: it says what the text is and
 * whether it is another one than in the file. Used on the JavaFX Application Thread.
 */
public final class OrgEditor {
  private static final String STYLESHEET = "/orgami/app/note/note.css";

  private final Messages messages;
  private final EditorControl control;
  private final KeyLayer layer;
  private final OrgMode mode;
  private final Label title = new Label();
  private final Label place = new Label();
  private final Label readOnly = new Label();
  private final Label mark = new Label();
  private final Button save = new Button();
  private final Button close = new Button();
  private final VBox page = new VBox();
  private final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper(this, "modified");
  private final BooleanProperty writable = new SimpleBooleanProperty(this, "writable");
  private Passage passage;
  private Preferences preferences = Preferences.DEFAULTS;
  private Runnable onSave = () -> {};
  private Runnable onClose = () -> {};
  private Runnable onEdit = () -> {};

  public OrgEditor(Messages messages) {
    this.messages = messages;
    control = new EditorControl(messages);
    layer = new KeyLayer(control, messages);
    mode = OrgMode.install(layer, this::settings);
    layer.setOnSave(() -> onSave.run());
    bindKeys(layer);

    control
        .document()
        .addListener(_ -> {
          compare();
          onEdit.run();
        });
    // The label of a text area is its text, so its name goes in the help.
    title.setLabelFor(control);
    title.getStyleClass().add("note-title");
    place.getStyleClass().add("note-place");
    // Always as high, so that the text does not move with the first key.
    mark.getStyleClass().add("note-mark");
    mark.setText(messages.text("note-editor.modified"));
    mark.visibleProperty().bind(modified);
    save.setText(messages.text("note-editor.save"));
    save.setAccessibleHelp(messages.text("note-editor.save.help"));
    save.disableProperty().bind(modified.not().or(writable.not()));
    save.setOnAction(_ -> {
      control.requestFocus();
      onSave.run();
    });
    close.setText(messages.text("note-editor.close"));
    close.setAccessibleHelp(messages.text("note-editor.close.help"));
    close.setOnAction(_ -> onClose.run());
    Region space = new Region();
    HBox.setHgrow(space, Priority.ALWAYS);
    ModeIndicator indicator = new ModeIndicator(layer, messages);
    for (Region fixed : List.of(mark, indicator, save, close)) {
      fixed.setMinWidth(Region.USE_PREF_SIZE);
    }
    HBox header = new HBox(new VBox(title, place), space, mark, indicator, save, close);
    header.getStyleClass().add("note-header");
    readOnly.getStyleClass().add("file-banner");
    readOnly.setWrapText(true);
    readOnly.setMaxWidth(Double.MAX_VALUE);
    readOnly.setMinHeight(Region.USE_PREF_SIZE);
    readOnly.visibleProperty().bind(writable.not());
    readOnly.managedProperty().bind(readOnly.visibleProperty());

    VBox.setVgrow(control, Priority.ALWAYS);
    page.getStyleClass().add("note-page");
    page.getStylesheets().add(stylesheet());
    page.getChildren().addAll(header, readOnly, control);
    // Only when the key map had no use for it: in Vim it always has one.
    page.addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            onClose.run();
          }
        });
  }

  /**
   * Where the commands of the text will be given their keys: those of the structure, of lists, of
   * tables and of links. It is called once, when the editor is made; what is bound here works in
   * every key map (see {@link KeyLayer#bind}).
   */
  private static void bindKeys(KeyLayer keys) {}

  private static String stylesheet() {
    URL url = OrgEditor.class.getResource(STYLESHEET);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + STYLESHEET);
    }
    return url.toExternalForm();
  }

  public Node node() {
    return page;
  }

  /** Sets what saves the text, for the button and for the key maps that have a key for it. */
  public void setOnSave(Runnable action) {
    onSave = action;
  }

  /** Sets what leaves the page, for the button and for Escape. */
  public void setOnClose(Runnable action) {
    onClose = action;
  }

  /** Sets what is told of each change of the text. */
  public void setOnEdit(Runnable action) {
    onEdit = action;
  }

  // --- What is open ----------------------------------------------------------

  /** Shows a passage from its first line, with nothing to undo. */
  public void open(Passage opened, SessionState state) {
    passage = opened;
    follow(state);
    mode.setSettings(this::settings);
    control.load(opened.text(), opened.newLine());
    layer.reset();
    mode.foldAtStart(opened.file().settings().folded());
    compare();
  }

  /** Forgets the passage. */
  public void forget() {
    passage = null;
    control.load("");
    layer.reset();
    compare();
  }

  /** Takes the preferences and the state of the file, not its text. */
  public void follow(SessionState state) {
    if (!preferences.equals(state.preferences())) {
      preferences = state.preferences();
      layer.use(preferences.editor().keymap());
      mode.setSettings(this::settings);
    }
    if (passage == null) {
      return;
    }
    FileSnapshot file = state.content().files().get(passage.path());
    boolean mayWrite = file != null && file.readOnlyReasons().isEmpty();
    writable.set(mayWrite);
    control.editableProperty().set(mayWrite);
    readOnly.setText(
        file == null
            ? ""
            : messages.text("file.read-only")
                + "\n"
                + file.readOnlyReasons().stream()
                    .map(reason -> ReadOnlyTexts.text(reason, messages))
                    .collect(Collectors.joining("\n")));
    describe(state);
  }

  private void describe(SessionState state) {
    String fileTitle = OutlinePage.title(state, passage.path());
    String name = passage.path().getFileName().toString();
    title.setText(
        switch (passage.extent()) {
          case SECTION, SUBTREE -> {
            String own = passage.entry().orElseThrow().title();
            yield own.isBlank() ? messages.text("note-editor.untitled") : own;
          }
          case BEFORE_FIRST_HEADLINE, WHOLE_FILE -> fileTitle;
        });
    String extent =
        messages.text(
            switch (passage.extent()) {
              case SECTION -> "note-editor.extent.section";
              case SUBTREE -> "note-editor.extent.subtree";
              case BEFORE_FIRST_HEADLINE -> "note-editor.extent.start";
              case WHOLE_FILE -> "note-editor.extent.file";
            });
    place.setText(name + " · " + extent);
    control.setAccessibleHelp(messages.text("note-editor.name", title.getText(), name));
  }

  /**
   * The settings of the text. A whole file says itself which keywords it has; another part gives
   * way to what the file says elsewhere.
   */
  private Settings settings(Document declarations) {
    return passage == null || passage.extent() == Extent.WHOLE_FILE
        ? new SettingsReader(preferences).settings(declarations)
        : passage.file().settings();
  }

  public Optional<Passage> passage() {
    return Optional.ofNullable(passage);
  }

  /** The name of what is open: the title of the entry, or that of the file. */
  public String title() {
    return title.getText();
  }

  /** The text as it would be saved, line endings included. */
  public String text() {
    return control.text();
  }

  /** Whether the text is another one than in the file. */
  public ReadOnlyBooleanProperty modifiedProperty() {
    return modified.getReadOnlyProperty();
  }

  public boolean isModified() {
    return modified.get();
  }

  /** Whether the file may be written. */
  public boolean isWritable() {
    return writable.get();
  }

  private void compare() {
    modified.set(
        passage != null
            && (control.document().length() != passage.text().length()
                || !control.text().equals(passage.text())));
  }

  // --- The text in the file is another one -----------------------------------

  /**
   * Takes the same passage from a later state of the file. The text that is typed stays; it may be
   * the same as in the file now.
   */
  public void rebase(Passage now) {
    passage = now;
    mode.setSettings(this::settings);
    compare();
  }

  /**
   * Does the same and takes its text too, as one step that can be undone. Only the lines that
   * differ are replaced: the folds, the caret and what was undone before stay.
   */
  public void take(Passage now) {
    rebase(now);
    if (!modified.get()) {
      return;
    }
    Selection before = control.selection();
    int[][] places = new int[1][];
    control.document().asOneStep(() -> places[0] = replaceLines(now.text()));
    Selection after =
        new Selection(moved(before.anchor(), places[0]), moved(before.caret(), places[0]));
    if (!after.equals(control.selection())) {
      control.select(after.anchor(), after.caret());
    }
  }

  private TextPoint moved(TextPoint point, int[] places) {
    return control.document().clamp(new TextPoint(places[point.line()], point.column()));
  }

  /**
   * Replaces the lines that differ.
   *
   * @return for each line there was, the one that is in its place
   */
  private int[] replaceLines(String wanted) {
    TextDocument document = control.document();
    int[] places = new int[document.lineCount()];
    List<LineDiff.Line> lines =
        LineDiff.between(SourceText.of(document.text()), SourceText.of(wanted)).lines();
    int old = 0;
    int now = 0;
    for (int at = 0; at < lines.size(); ) {
      if (lines.get(at).kind() == LineDiff.Kind.KEPT) {
        places[old++] = now++;
        at++;
        continue;
      }
      int removed = 0;
      int added = 0;
      StringBuilder text = new StringBuilder();
      for (; at < lines.size() && lines.get(at).kind() != LineDiff.Kind.KEPT; at++) {
        if (lines.get(at).kind() == LineDiff.Kind.REMOVED) {
          removed++;
        } else {
          added++;
          text.append(lines.get(at).text());
        }
      }
      for (int i = 0; i < removed; i++) {
        places[old + i] = now + Math.min(i, Math.max(added - 1, 0));
      }
      // A last line without a line break has no next one that it could end at.
      TextPoint end =
          now + removed < document.lineCount() ? new TextPoint(now + removed, 0) : document.end();
      control.replace(new TextPoint(now, 0), end, text.toString());
      old += removed;
      now += added;
    }
    if (old < places.length) {
      // The empty line after the last line break.
      places[old] = now;
    }
    return places;
  }

  // --- The keyboard ----------------------------------------------------------

  public void requestFocus() {
    control.requestFocus();
  }

  /** Whether the text has the keyboard. */
  public ReadOnlyBooleanProperty focusedProperty() {
    return control.focusedProperty();
  }

  public boolean canUndo() {
    return control.document().canUndo();
  }

  public boolean canRedo() {
    return control.document().canRedo();
  }

  public void undo() {
    control.undo();
  }

  public void redo() {
    control.redo();
  }
}
