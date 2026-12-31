package orgami.app.journal;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.controls.SidebarView;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.app.model.KeptPlaces;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarItem.Key;
import orgami.app.model.SidebarModel;
import orgami.app.theme.Icon;

/**
 * The column of the Wiki: a field that finds notes by their names, then the lines of the notes as
 * the sidebar has them. The cursor follows the page that is shown, unless the user is walking in
 * the lines. Used on the JavaFX Application Thread.
 */
final class WikiColumn extends VBox {
  private final Messages messages;
  private final TextField field = new SpokenField();
  private final SidebarView lines;
  private final Label nothing = new Label();
  private SidebarModel notes = SidebarModel.EMPTY;

  /** Where the notes are, for a column without any. */
  private String place = "";

  private boolean loaded;
  private Optional<Path> shown = Optional.empty();
  private Consumer<Key> onChoose = _ -> {};

  WikiColumn(Messages messages) {
    this.messages = messages;
    getStyleClass().add("wiki-column");
    field.getStyleClass().add("wiki-field");
    field.setPromptText(messages.text("wiki.filter"));
    field.setAccessibleText(messages.text("wiki.filter"));
    HBox.setHgrow(field, Priority.ALWAYS);
    HBox search = new HBox(Icon.SEARCH.node(), field);
    search.getStyleClass().add("wiki-filter");
    lines = SidebarView.withoutMonth(messages, messages.text("wiki.notes"));
    VBox.setVgrow(lines, Priority.ALWAYS);
    nothing.getStyleClass().add("wiki-nothing");
    nothing.setWrapText(true);
    nothing.managedProperty().bind(nothing.visibleProperty());
    nothing.setVisible(false);
    getChildren().addAll(search, nothing, lines);
    field.textProperty().addListener((_, _, _) -> showLines());
    field.setOnKeyPressed(this::pressed);
    addEventHandler(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE && !field.getText().isEmpty()) {
            field.clear();
            event.consume();
          }
        });
  }

  void setOnChoose(Consumer<Key> action) {
    onChoose = action;
    lines.setOnChoose(action);
  }

  private void pressed(KeyEvent event) {
    if (event.isShortcutDown() || event.isAltDown() || event.isShiftDown()) {
      return;
    }
    switch (event.getCode()) {
      case DOWN -> {
        lines.focusLines();
        event.consume();
      }
      case ENTER -> {
        lines.rows().stream()
            .map(SidebarModel.Row::key)
            .filter(key -> !field.getText().isBlank() && file(key).isPresent())
            .findFirst()
            .ifPresent(key -> {
              lines.goTo(key);
              onChoose.accept(key);
            });
        event.consume();
      }
      default -> {}
    }
  }

  // --- What is shown ---------------------------------------------------------

  void show(SidebarModel value) {
    notes = value;
    loaded = true;
    showLines();
  }

  /** Sets the words for where the notes are. */
  void setPlace(String value) {
    if (!value.equals(place)) {
      place = value;
      showNothing();
    }
  }

  private void showLines() {
    if (field.getText().isBlank()) {
      lines.show(notes);
    } else {
      lines.showFound(notes.named(field.getText()));
    }
    showNothing();
    follow();
  }

  /** The titles of groups without a line are not there either. */
  private void showNothing() {
    boolean none = loaded && lines.rows().isEmpty();
    nothing.setText(
        !none
            ? ""
            : hasNotes()
                ? messages.text("wiki.filter.none")
                : messages.text("wiki.none") + (place.isEmpty() ? "" : "\n" + place));
    nothing.setVisible(none);
    lines.setVisible(!none);
    field.setDisable(loaded && !hasNotes());
  }

  /** Whether there is a note at all; so it is as long as that is not known. */
  boolean hasNotes() {
    return !loaded || !notes.sections().isEmpty();
  }

  /** Marks the lines of the page that is shown. */
  void mark(Set<Key> keys, Optional<Path> note) {
    lines.mark(keys, Set.of());
    shown = note;
    follow();
  }

  private void follow() {
    if (shown.isEmpty()
        || lines.focusWithinLinesProperty().get()
        || lines.currentProperty().get().flatMap(WikiColumn::file).equals(shown)) {
      return;
    }
    if (lines.goTo(new SidebarItem.Note(shown.get()))) {
      return;
    }
    // Its folder is closed; it was opened last.
    for (KeptPlaces.Opening opening : KeptPlaces.Opening.values()) {
      if (lines.goTo(new SidebarItem.Recent(new KeptPlaces.Place(shown.get(), opening)))) {
        return;
      }
    }
  }

  /** Returns the file of a line that is one of a note. */
  static Optional<Path> file(Key key) {
    return switch (key) {
      case SidebarItem.Note(Path path) -> Optional.of(path);
      case SidebarItem.Pinned(KeptPlaces.Place kept) -> Optional.of(kept.file());
      case SidebarItem.Recent(KeptPlaces.Place kept) -> Optional.of(kept.file());
      default -> Optional.empty();
    };
  }

  // --- What is there ---------------------------------------------------------

  SidebarView lines() {
    return lines;
  }

  TextField field() {
    return field;
  }

  /** Gives the keyboard to the lines, on that of a folder if it is given. */
  void focus(Optional<Path> folder) {
    folder.ifPresent(path -> lines.goTo(new SidebarItem.NoteFolder(path)));
    lines.focusLines();
  }

  Label nothing() {
    return nothing;
  }
}
