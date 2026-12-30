package orgami.app.controls;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * Asks which word is to be changed in all the files, and into what. What the change would do is
 * said under the fields while they change. Enter makes it, Escape changes nothing.
 */
public final class UpkeepSheet extends VBox {
  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

  /** What takes the place of the word. */
  public enum Into {
    /** Something that is typed. */
    NAME,
    /** Another word of the list. */
    OTHER,
    NOTHING
  }

  /**
   * What the user wants.
   *
   * @param into empty if nothing takes the place of the word, or as long as nothing is given
   * @param option whether the user has ticked the box, if there is one
   */
  public record Wanted(String word, String into, boolean option) {
    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Wanted[]";
    }
  }

  /**
   * What is said of a wish.
   *
   * @param possible whether it can be made
   */
  public record Review(String text, boolean possible) {
    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Review[possible=" + possible + "]";
    }
  }

  private final List<String> words;
  private final Function<Wanted, Review> review;
  private final ComboBox<String> word = new ComboBox<>();
  private final ComboBox<String> other = new ComboBox<>();
  private final TextField name = new SpokenField();
  private final CheckBox option = new CheckBox();
  private Predicate<String> offered = _ -> false;
  private final Label remark = new Label();
  private final Button yes;
  private final Into into;
  private final boolean given;
  private Consumer<Optional<Wanted>> answer;

  /**
   * @param keys the texts of this sheet begin with it: {@code .title}, {@code .word}, {@code .yes}
   * @param words those that can be changed, at least one
   * @param chosen the one to change, if the user has said it already
   * @param review receives every wish on its way
   * @param answer called once; with nothing if nothing is to be changed
   */
  public UpkeepSheet(
      Messages messages,
      String keys,
      Into into,
      List<String> words,
      Optional<String> chosen,
      Function<Wanted, Review> review,
      Consumer<Optional<Wanted>> answer) {
    this.words = List.copyOf(words);
    this.into = into;
    this.review = review;
    this.answer = answer;
    this.given = chosen.filter(words::contains).isPresent();
    getStyleClass().addAll("sheet", "days-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    Label title = new Label(messages.text(keys + ".title"));
    title.getStyleClass().add("sheet-title");
    title.setWrapText(true);
    word.getItems().setAll(words);
    word.getSelectionModel().select(chosen.filter(words::contains).orElse(words.getFirst()));
    GridPane fields = new GridPane();
    fields.getStyleClass().add("days-fields");
    fields.addRow(0, label(messages.text(keys + ".word"), word), word);
    switch (into) {
      case NAME -> fields.addRow(1, label(messages.text("upkeep.name"), name), name);
      case OTHER -> fields.addRow(1, label(messages.text("upkeep.other"), other), other);
      case NOTHING -> {}
    }
    remark.getStyleClass().add("days-remark");
    remark.setWrapText(true);
    remark.setMinHeight(USE_PREF_SIZE);
    yes = new Button(messages.text(keys + ".yes"));
    yes.getStyleClass().add("primary-button");
    yes.setOnAction(_ -> accept());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(yes, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(title, fields, remark, actions);

    name.setText(word.getValue());
    offerOthers();
    word.valueProperty()
        .addListener((_, before, _) -> {
          if (name.getText().equals(before)) {
            name.setText(word.getValue());
          }
          offerOthers();
          offerOption();
          explain();
        });
    name.textProperty().addListener((_, _, _) -> explain());
    other.valueProperty().addListener((_, _, _) -> explain());
    explain();
    addEventFilter(KeyEvent.KEY_PRESSED, event -> keyPressed(event, cancel));
  }

  /**
   * Adds a box to tick, which is not ticked at first.
   *
   * @param offered whether it can be for a word
   */
  public void addOption(String text, Predicate<String> offered) {
    this.offered = offered;
    option.setText(text);
    option.setWrapText(true);
    getChildren().add(2, option);
    option.selectedProperty().addListener((_, _, _) -> explain());
    offerOption();
  }

  private void offerOption() {
    option.setDisable(!offered.test(word.getValue()));
    if (option.isDisabled()) {
      option.setSelected(false);
    }
  }

  private static Label label(String text, Node field) {
    Label label = new Label(text);
    label.setMinWidth(USE_PREF_SIZE);
    label.setLabelFor(field);
    field.setAccessibleText(text);
    return label;
  }

  private void keyPressed(KeyEvent event, Button cancel) {
    if (word.isShowing() || other.isShowing()) {
      return;
    }
    if (event.getCode() == KeyCode.ESCAPE) {
      event.consume();
      answer(Optional.empty());
    } else if (event.getCode() == KeyCode.ENTER) {
      // With a modifier it is a shortcut of the window, pressed once too often.
      event.consume();
      if (!event.isShortcutDown() && cancel.isFocused()) {
        answer(Optional.empty());
      } else if (!event.isShortcutDown()) {
        accept();
      }
    }
  }

  /** The word to change. */
  public ComboBox<String> word() {
    return word;
  }

  /** The other word of the list that takes its place. */
  public ComboBox<String> other() {
    return other;
  }

  /** Where a name is typed. */
  public TextField name() {
    return name;
  }

  /** The box to tick. */
  public CheckBox option() {
    return option;
  }

  /** What is said of the wish. */
  public String remark() {
    return remark.getText();
  }

  @Override
  public void requestFocus() {
    if (!given) {
      word.requestFocus();
      return;
    }
    switch (into) {
      case NAME -> {
        name.requestFocus();
        name.selectAll();
      }
      case OTHER -> other.requestFocus();
      case NOTHING -> yes.requestFocus();
    }
  }

  private void offerOthers() {
    String before = other.getValue();
    other.getItems().setAll(words.stream().filter(one -> !one.equals(word.getValue())).toList());
    other.setValue(other.getItems().contains(before) ? before : null);
  }

  private Wanted wanted() {
    return new Wanted(
        word.getValue(),
        switch (into) {
          case NAME -> name.getText().strip();
          case OTHER -> other.getValue() == null ? "" : other.getValue();
          case NOTHING -> "";
        },
        option.isSelected());
  }

  private void explain() {
    Review now = review.apply(wanted());
    remark.setText(now.text());
    remark.pseudoClassStateChanged(INVALID, !now.possible());
    yes.setDisable(!now.possible());
    for (Node field : List.of(word, other, name, option, yes)) {
      field.setAccessibleHelp(now.text());
    }
  }

  private void accept() {
    if (!yes.isDisabled()) {
      answer(Optional.of(wanted()));
    }
  }

  private void answer(Optional<Wanted> value) {
    Consumer<Optional<Wanted>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
