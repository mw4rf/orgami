package orgami.app.journal;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.TextFieldSkin;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import orgami.app.controls.QueryNote;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.app.journal.SearchWords.Part;
import orgami.app.theme.Icon;
import orgami.engine.query.QueryError;

/**
 * The field of the search page. What is typed is a text and stays one; each condition of it is
 * drawn as a token, a surface behind its words, as soon as the caret is past it. With the caret in
 * a condition or at its end, by the arrows, a click or Backspace, the token opens: its words are
 * changed as any text is. Used on the JavaFX Application Thread.
 */
final class SearchField extends HBox {
  /** As long as in the field of the other layouts. */
  private static final Duration PAUSE = Duration.millis(200);

  /** How far a token goes beyond its words; two of them have a space between them. */
  private static final double MARGIN = 2;

  private final TextField field = new SpokenField();
  private final Pane tokens = new Pane();
  private final SearchWords words;
  private final Messages messages;
  private final StackPane overlay;
  private final PauseTransition pause = new PauseTransition(PAUSE);
  private Runnable onTyping = () -> {};
  private Consumer<String> onSearch = _ -> {};

  /** Made for the first problem; most searches have none. */
  private Optional<QueryNote> note = Optional.empty();

  private List<Part> conditions = List.of();
  private boolean setting;

  /**
   * @param overlay what lies over the content of the window
   */
  SearchField(StackPane overlay, SearchWords words, Messages messages) {
    this.overlay = overlay;
    this.words = words;
    this.messages = messages;
    getStyleClass().add("found-query");
    field.getStyleClass().add("found-field");
    field.setPromptText(messages.text("search.page.prompt"));
    field.setAccessibleText(messages.text("search.page.prompt"));
    tokens.setMouseTransparent(true);
    tokens.setManaged(false);
    Rectangle clip = new Rectangle();
    tokens.setClip(clip);
    StackPane box =
        new StackPane(tokens, field) {
          @Override
          protected void layoutChildren() {
            super.layoutChildren();
            tokens.resizeRelocate(0, 0, getWidth(), getHeight());
            clip.setWidth(getWidth());
            clip.setHeight(getHeight());
            drawTokens();
          }
        };
    HBox.setHgrow(box, Priority.ALWAYS);
    getChildren().addAll(Icon.SEARCH.node(), box);
    // What is over the window does not go with the page.
    field
        .sceneProperty()
        .addListener((_, _, scene) -> {
          if (scene == null) {
            hideNote();
          }
        });

    pause.setOnFinished(_ -> onSearch.accept(field.getText()));
    field.textProperty().addListener((_, _, _) -> textChanged());
    field.caretPositionProperty().addListener((_, _, _) -> field.requestLayout());
    field.focusedProperty().addListener((_, _, _) -> drawTokens());
    // A long text moves in its field with the caret, once the field has seen the caret move.
    field
        .needsLayoutProperty()
        .addListener((_, _, needed) -> {
          if (!needed) {
            drawTokens();
          }
        });
  }

  TextField field() {
    return field;
  }

  /** The text has changed: what is being computed is of no use any more. */
  void setOnTyping(Runnable action) {
    onTyping = action;
  }

  /** Receives what was typed, blank or not, after a short pause. */
  void setOnSearch(Consumer<String> action) {
    onSearch = action;
  }

  /** Shows the text of the page, unless the user is typing another one. */
  void show(String text) {
    if (!isPending() && !text.equals(field.getText())) {
      setting = true;
      field.setText(text);
      field.end();
      setting = false;
    }
  }

  /** Whether the last text that was typed was not asked for yet. */
  boolean isPending() {
    return pause.getStatus() == PauseTransition.Status.RUNNING;
  }

  /** Asks now for what was typed, if that was not done. */
  void flush() {
    if (isPending()) {
      pause.stop();
      onSearch.accept(field.getText());
    }
  }

  /** Forgets the search that was about to be asked for. */
  void stop() {
    pause.stop();
  }

  /** Shows what is wrong in the text as it is typed, and where. */
  void mark(Optional<QueryError> problem) {
    if (problem.isEmpty()) {
      hideNote();
      return;
    }
    if (note.isEmpty()) {
      note = Optional.of(new QueryNote(field, overlay));
    }
    QueryError error = problem.get();
    note.get()
        .show(
            messages.text("search.problem", messages.text(error.kind().key()), error.offset() + 1),
            error.offset(),
            error.length());
  }

  private void hideNote() {
    note.ifPresent(QueryNote::hide);
  }

  private void textChanged() {
    conditions = words.read(field.getText()).conditions();
    if (setting) {
      return;
    }
    hideNote();
    onTyping.run();
    if (field.getText().isBlank()) {
      pause.stop();
      onSearch.accept(field.getText());
    } else {
      pause.playFromStart();
    }
  }

  // --- Tokens ----------------------------------------------------------------

  /** Whether the caret is in a condition or at its end, where it is being typed. */
  private boolean isOpen(Part part) {
    int caret = field.getCaretPosition();
    return field.isFocused() && caret > part.start() && caret <= part.end();
  }

  private void drawTokens() {
    if (!(field.getSkin() instanceof TextFieldSkin skin)) {
      return;
    }
    int length = field.getLength();
    List<Part> closed =
        conditions.stream().filter(part -> part.end() <= length && !isOpen(part)).toList();
    while (tokens.getChildren().size() < closed.size()) {
      Region token = new Region();
      token.getStyleClass().add("found-token");
      token.setManaged(false);
      tokens.getChildren().add(token);
    }
    tokens.getChildren().remove(closed.size(), tokens.getChildren().size());
    Insets insets = field.getInsets();
    double left = field.getLayoutX() + insets.getLeft() - MARGIN;
    double right = field.getLayoutX() + field.getWidth() - insets.getRight() + MARGIN;
    for (int i = 0; i < closed.size(); i++) {
      Part part = closed.get(i);
      Rectangle2D first = skin.getCharacterBounds(part.start());
      Rectangle2D last = skin.getCharacterBounds(part.end() - 1);
      double from = field.getLayoutX() + first.getMinX() - MARGIN;
      double to = field.getLayoutX() + last.getMaxX() + MARGIN;
      Region token = (Region) tokens.getChildren().get(i);
      // The part of a long text that is out of sight has no token beside the field.
      token.setVisible(to > left && from < right);
      double start = Math.max(from, left);
      token.resizeRelocate(
          Math.round(start),
          Math.round(field.getLayoutY() + first.getMinY() - 1),
          Math.round(Math.max(0, Math.min(to, right) - start)),
          Math.round(first.getHeight() + 2));
    }
  }
}
