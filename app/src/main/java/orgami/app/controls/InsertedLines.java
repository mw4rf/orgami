package orgami.app.controls;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.orgcore.edit.LineDiff;

/** The lines that a change would add to a file, between those that are there. */
public final class InsertedLines extends VBox {
  /** A new entry is seldom longer; the file has the rest. */
  private static final int MOST = 60;

  private final Messages messages;
  private List<LineDiff.Line> lines = List.of();

  public InsertedLines(Messages messages) {
    this.messages = messages;
    getStyleClass().add("inserted-lines");
    setAccessibleRole(AccessibleRole.TEXT);
  }

  /** Shows the changes of a file with a line of it on each side. */
  public void show(LineDiff diff) {
    lines = diff.withContext(1).lines();
    getChildren().setAll(lines.stream().limit(MOST).map(InsertedLines::line).toList());
    if (lines.size() > MOST) {
      Label more = new Label(messages.count("capture.preview.more", lines.size() - MOST));
      more.getStyleClass().add("inserted-more");
      getChildren().add(more);
    }
    setAccessibleText(
        messages.text("capture.preview")
            + "\n"
            + lines.stream()
                .filter(line -> line.kind() == LineDiff.Kind.ADDED)
                .map(line -> line.text().stripTrailing())
                .collect(Collectors.joining("\n")));
  }

  /** Shows a text in place of the lines. */
  public void explain(String text) {
    lines = List.of();
    Label label = new Label(text);
    label.getStyleClass().add("inserted-more");
    label.setWrapText(true);
    getChildren().setAll(label);
    setAccessibleText(text);
  }

  /** The lines that are shown. */
  public List<LineDiff.Line> lines() {
    return lines;
  }

  private static Label line(LineDiff.Line line) {
    String sign =
        switch (line.kind()) {
          case ADDED -> "+ ";
          case REMOVED -> "- ";
          default -> "  ";
        };
    Label label = new Label(sign + line.text().stripTrailing().replace("\t", "    "));
    label
        .getStyleClass()
        .addAll("source-text", "inserted-" + line.kind().name().toLowerCase(Locale.ROOT));
    label.setMaxWidth(Double.MAX_VALUE);
    // Nothing of what is written is cut off here.
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }
}
