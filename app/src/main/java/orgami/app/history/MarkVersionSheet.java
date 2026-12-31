package orgami.app.history;

import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.app.session.Marking;
import orgami.engine.sync.VersionName;
import orgami.engine.sync.VersionNames;

/**
 * Asks for the words of the version that is to be marked. It stays open, with the words and the
 * reason, as long as they cannot be taken or git has made no version. Enter takes them; Escape
 * closes it, which stops nothing that git has begun. Used on the JavaFX Application Thread.
 *
 * <p>The field has one line: a line break that is pasted is not taken.
 */
public final class MarkVersionSheet extends VBox {
  /** Marks a version, and gives the end once. */
  @FunctionalInterface
  public interface Marker extends BiConsumer<VersionName, Consumer<Marking>> {}

  private final Messages messages;
  private final VersionNames names;
  private final Marker marker;
  private final Runnable onClose;
  private final TextField field = new SpokenField();
  private final Label state = new Label();
  private final Label problem = new Label();
  private final Label help = new Label();
  private final Button mark;
  private boolean working;

  /**
   * @param names says which words can be a name
   * @param isUnsaved whether something is typed that the version will not have
   * @param marker called for each words that can be taken, not again before its end
   * @param onClose called when the version is made, or when the user gives up
   */
  public MarkVersionSheet(
      Messages messages, VersionNames names, boolean isUnsaved, Marker marker, Runnable onClose) {
    this.messages = messages;
    this.names = names;
    this.marker = marker;
    this.onClose = onClose;
    getStyleClass().addAll("sheet", "mark-version");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    field.setAccessibleText(messages.text("mark.name"));
    field.setPromptText(messages.text("mark.name.prompt"));
    field.textProperty().addListener((_, _, _) -> check());
    mark = new Button(messages.text("mark.do"));
    mark.getStyleClass().add("primary-button");
    mark.setOnAction(_ -> take());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> onClose.run());
    FlowPane actions = new FlowPane(mark, cancel);
    actions.getStyleClass().add("sheet-actions");
    Label unsaved = label(new Label(), "sheet-text");
    getChildren()
        .addAll(
            label(new Label(messages.text("mark.title")), "sheet-title"),
            label(new Label(messages.text("mark.text")), "sheet-text"),
            unsaved,
            field,
            label(state, "sheet-text"),
            label(problem, "refusal-text"),
            label(help, "sheet-text"),
            actions);
    set(unsaved, isUnsaved ? messages.text("mark.unsaved") : "");
    set(state, "");
    say("", "");
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            onClose.run();
          } else if (event.getCode() == KeyCode.ENTER && field.isFocused()) {
            event.consume();
            take();
          }
        });
  }

  private static Label label(Label label, String styleClass) {
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  private static void set(Label label, String text) {
    label.setText(text);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }

  /** Where the words are typed. */
  public TextField field() {
    return field;
  }

  @Override
  public void requestFocus() {
    field.requestFocus();
  }

  /** While somebody types, only too many words are worth a remark. */
  private void check() {
    boolean tooLong =
        VersionName.refusal(field.getText())
            .filter(VersionName.Refusal.TOO_LONG::equals)
            .isPresent();
    say(tooLong ? refusal(VersionName.Refusal.TOO_LONG) : "", "");
  }

  private String refusal(VersionName.Refusal reason) {
    if (reason != VersionName.Refusal.TOO_LONG) {
      return messages.text("mark.refused." + kebab(reason));
    }
    String words = VersionName.trimmed(field.getText());
    return messages.count(
        "mark.refused.too-long", words.codePointCount(0, words.length()) - VersionName.MAX);
  }

  private void take() {
    if (working) {
      return;
    }
    String typed = field.getText();
    var reason = names.refusal(typed);
    if (reason.isPresent()) {
      say(refusal(reason.get()), "");
      field.requestFocus();
      return;
    }
    working(true);
    say("", "");
    marker.accept(new VersionName(VersionName.trimmed(typed)), this::ended);
  }

  private void working(boolean now) {
    working = now;
    field.setEditable(!now);
    mark.setDisable(now);
    set(state, now ? messages.text("mark.running") : "");
    if (now) {
      // The button that is disabled may have had the keyboard.
      field.requestFocus();
    }
  }

  private void ended(Marking marking) {
    working(false);
    if (marking instanceof Marking.Marked) {
      onClose.run();
      return;
    }
    say(messages.text("mark.outcome.failed", reason(messages, marking)) + ".", help(marking));
    field.requestFocus();
  }

  private void say(String text, String whatToDo) {
    set(problem, text);
    set(help, whatToDo);
    field.setAccessibleHelp((text + " " + whatToDo).strip());
  }

  /** Why no version was made, in a few words; empty if one was. */
  public static String reason(Messages messages, Marking marking) {
    return switch (marking) {
      case Marking.Marked _ -> "";
      case Marking.Failed(var reason) -> messages.text("sync.failure." + kebab(reason));
      case Marking.NotStarted(var reason) -> messages.text("sync.not-started." + kebab(reason));
      case Marking.ConflictWaits _ -> messages.text("mark.failed.conflict");
      case Marking.NoGit _ -> messages.text("mark.failed.no-git");
    };
  }

  private String help(Marking marking) {
    return help(messages, marking);
  }

  /** What the user can do about it; empty if a version was made. */
  public static String help(Messages messages, Marking marking) {
    return switch (marking) {
      case Marking.Marked _ -> "";
      case Marking.Failed(var reason) -> messages.text("sync.help." + kebab(reason));
      case Marking.NotStarted(var reason) ->
          messages.text("sync.not-started.help." + kebab(reason));
      case Marking.ConflictWaits _ -> messages.text("mark.help.conflict");
      case Marking.NoGit _ -> messages.text("mark.help.no-git");
    };
  }

  private static String kebab(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
