package orgami.app.history;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.engine.git.Questions.Kind;
import orgami.engine.git.Questions.Question;

/**
 * Shows a question of ssh or of git, in their own words, and takes the answer. Escape answers
 * nothing. A sheet appears by itself while something else may be typed: so the key that is pressed
 * at that moment never says yes, as the button that refuses has the focus.
 */
public final class GitQuestionSheet extends VBox {
  /** More than a question has; a server may send any length. */
  private static final int MAX_TEXT = 2_000;

  private final FlowPane actions = new FlowPane();
  private final Optional<TextField> field;
  private Consumer<Optional<char[]>> answer;

  /**
   * @param answer called once; the characters are the receiver's, who clears them
   */
  public GitQuestionSheet(Messages messages, Question question, Consumer<Optional<char[]>> answer) {
    this.answer = answer;
    String kind = question.kind().name().toLowerCase(Locale.ROOT);
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    getChildren()
        .addAll(
            label(messages.text("git.question.title." + kind), "sheet-title"),
            label(cut(question.text().strip()), "sheet-question"),
            label(messages.text("git.question.origin." + kind), "sheet-text"));
    this.field =
        switch (question.kind()) {
          case SECRET -> Optional.of(new PasswordField());
          case TEXT -> Optional.of(new SpokenField());
          case CONFIRM, NOTICE -> Optional.empty();
        };
    field.ifPresent(one -> {
      one.setAccessibleText(messages.text("git.question.field." + kind));
      getChildren().add(one);
    });
    if (question.kind() != Kind.NOTICE) {
      Button give = new Button(messages.text("git.question.give." + kind));
      // The colour says what Enter does, and here it does not say yes.
      if (question.kind() != Kind.CONFIRM) {
        give.getStyleClass().add("primary-button");
      }
      give.setOnAction(_ -> give());
      actions.getChildren().add(give);
    }
    Button refuse = new Button(messages.text("git.question.refuse." + kind));
    refuse.setOnAction(_ -> answer(Optional.empty()));
    actions.getChildren().add(refuse);
    actions.getStyleClass().add("sheet-actions");
    getChildren().add(actions);
    addEventFilter(KeyEvent.KEY_PRESSED, this::press);
  }

  private void press(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE) {
      event.consume();
      answer(Optional.empty());
    } else if (event.getCode() == KeyCode.ENTER) {
      // With a modifier it is a shortcut of the window, pressed once too often.
      event.consume();
      if (event.isShortcutDown()) {
        return;
      }
      if (field.filter(Node::isFocused).isPresent()) {
        give();
      } else {
        actions.getChildren().stream()
            .filter(Node::isFocused)
            .map(Button.class::cast)
            .findFirst()
            .ifPresent(Button::fire);
      }
    }
  }

  /** Where the answer is typed; empty if there is nothing to type. */
  public Optional<TextField> field() {
    return field;
  }

  @Override
  public void requestFocus() {
    field.<Node>map(one -> one).orElse(actions.getChildren().getLast()).requestFocus();
  }

  private void give() {
    char[] typed =
        field
            .map(one -> {
              // Not by way of a text, which could not be cleared.
              CharSequence written = one.getCharacters();
              char[] characters = new char[written.length()];
              for (int i = 0; i < characters.length; i++) {
                characters[i] = written.charAt(i);
              }
              return characters;
            })
            .orElseGet(() -> new char[0]);
    answer(Optional.of(typed));
  }

  private void answer(Optional<char[]> value) {
    Consumer<Optional<char[]>> once = answer;
    answer = late -> late.ifPresent(characters -> Arrays.fill(characters, '\0'));
    field.ifPresent(TextField::clear);
    once.accept(value);
  }

  private static String cut(String text) {
    return text.length() <= MAX_TEXT
        ? text
        : text.substring(0, text.offsetByCodePoints(0, MAX_TEXT / 2)) + "…";
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }
}
