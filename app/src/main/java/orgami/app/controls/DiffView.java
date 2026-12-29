package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import orgami.app.i18n.Messages;
import orgami.app.model.DiffRows;
import orgami.app.model.DiffRows.Ending;
import orgami.app.model.DiffRows.Gap;
import orgami.app.model.DiffRows.Row;
import orgami.app.model.DiffRows.TextRow;
import orgami.orgcore.edit.LineDiff;

/**
 * The difference between two texts, line by line: the number of each line, a sign that says whether
 * it was added or removed, and its text, with an end that is not a plain newline. Long lines wrap.
 * A screen reader hears the same in words. Only the lines in sight have nodes. The arrows, Page Up,
 * Page Down, Home and End move from line to line.
 */
public final class DiffView extends StackPane {
  private static final PseudoClass ADDED = PseudoClass.getPseudoClass("added");
  private static final PseudoClass REMOVED = PseudoClass.getPseudoClass("removed");
  private static final PseudoClass GAP = PseudoClass.getPseudoClass("gap");

  private final Messages messages;
  private final ListView<Row> list = new ListView<>();
  private final Label instead = new Label();
  private Optional<Sides> sides = Optional.empty();
  private DiffRows rows = DiffRows.EMPTY;

  /** What the texts are, for a screen reader. */
  private record Sides(String before, String after) {}

  public DiffView(Messages messages) {
    this.messages = messages;
    getStyleClass().add("diff-view");
    setMinSize(0, 0);
    list.getStyleClass().add("diff-list");
    list.setAccessibleText(messages.text("diff.name"));
    list.setCellFactory(_ -> new Cell());
    instead.getStyleClass().add("diff-instead");
    instead.setWrapText(true);
    getChildren().addAll(list, instead);
    showText("");
  }

  /**
   * Names the two texts, when neither comes after the other: a screen reader says whose a line is
   * and not that it was added or removed.
   *
   * @param name of the whole
   */
  public void setSides(String name, String before, String after) {
    list.setAccessibleText(name);
    sides = Optional.of(new Sides(before, after));
  }

  /** Shows a difference from its first change. */
  public void show(LineDiff diff) {
    rows = DiffRows.of(diff);
    list.getItems().setAll(rows.rows());
    list.getSelectionModel().clearSelection();
    if (list.isFocused()) {
      list.getSelectionModel().selectFirst();
    }
    list.scrollTo(0);
    list.setVisible(true);
    instead.setVisible(false);
  }

  /** Shows a text in place of a difference. */
  public void showText(String text) {
    rows = DiffRows.EMPTY;
    list.getItems().clear();
    list.setVisible(false);
    instead.setText(text);
    instead.setVisible(true);
  }

  public DiffRows rows() {
    return rows;
  }

  @Override
  public void requestFocus() {
    list.requestFocus();
    if (list.getSelectionModel().isEmpty()) {
      list.getSelectionModel().selectFirst();
    }
  }

  private final class Cell extends WrappingCell<Row> {
    private final Label number;
    private final Label sign;
    private final Label text;
    private final Label end;

    Cell() {
      this(new Label(), new Label(), new Label(), new Label());
    }

    private Cell(Label number, Label sign, Label text, Label end) {
      super(new HBox(number, sign, text, end));
      this.number = number;
      this.sign = sign;
      this.text = text;
      this.end = end;
      getStyleClass().add("diff-line");
      number.getStyleClass().add("diff-number");
      number.setMinWidth(USE_PREF_SIZE);
      sign.getStyleClass().add("diff-sign");
      sign.setMinWidth(USE_PREF_SIZE);
      text.getStyleClass().add("diff-text");
      text.setWrapText(true);
      text.setMinWidth(0);
      text.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(text, Priority.ALWAYS);
      end.getStyleClass().add("diff-end");
      end.setMinWidth(USE_PREF_SIZE);
    }

    @Override
    protected void updateItem(Row row, boolean empty) {
      super.updateItem(row, empty);
      boolean filled = !empty && row != null;
      getGraphic().setVisible(filled);
      LineDiff.Kind kind = filled && row instanceof TextRow line ? line.kind() : null;
      pseudoClassStateChanged(ADDED, kind == LineDiff.Kind.ADDED);
      pseudoClassStateChanged(REMOVED, kind == LineDiff.Kind.REMOVED);
      pseudoClassStateChanged(GAP, filled && row instanceof Gap);
      switch (filled ? row : null) {
        case null -> show("", "", "", "", null);
        case Gap(int lines) -> {
          String said = messages.count("diff.gap", lines);
          show("", "", said, "", said);
        }
        case TextRow line -> {
          String ending =
              switch (line.ending()) {
                case LF -> "";
                case CRLF -> "CRLF";
                case NONE -> messages.text("diff.no-newline");
              };
          String text =
              line.cut() == 0
                  ? line.text()
                  : line.text() + " " + messages.count("diff.cut", line.cut());
          show(
              Integer.toString(line.number()),
              switch (line.kind()) {
                case ADDED -> "+";
                case REMOVED -> "−";
                case KEPT -> " ";
              },
              text,
              ending,
              spoken(line, text));
        }
      }
    }

    private String spoken(TextRow line, String text) {
      List<String> parts = new ArrayList<>();
      String number = messages.whole(line.number());
      parts.add(
          switch (line.kind()) {
            case ADDED ->
                sides
                    .map(names -> messages.text("diff.spoken.side", names.after(), number))
                    .orElseGet(() -> messages.text("diff.spoken.added", number));
            case REMOVED ->
                sides
                    .map(names -> messages.text("diff.spoken.side", names.before(), number))
                    .orElseGet(() -> messages.text("diff.spoken.removed", number));
            case KEPT -> messages.text("diff.spoken.kept", number);
          });
      parts.add(text.isBlank() ? messages.text("diff.spoken.empty") : text);
      if (line.ending() != Ending.LF) {
        parts.add(
            messages.text(line.ending() == Ending.CRLF ? "diff.spoken.crlf" : "diff.no-newline"));
      }
      return String.join(", ", parts);
    }

    private void show(String line, String mark, String content, String ending, String said) {
      number.setText(line);
      sign.setText(mark);
      text.setText(content);
      end.setText(ending);
      end.setVisible(!ending.isEmpty());
      end.setManaged(!ending.isEmpty());
      setAccessibleText(said);
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
