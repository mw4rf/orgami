package orgami.app.note;

import java.util.List;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.text.SourceText;

/** Shows the lines that differ between the text in the file and the one that was typed. */
final class Comparison extends ScrollPane {
  /** What is around each difference. */
  private static final int CONTEXT = 3;

  /** More would not be read; both texts can still be looked at. */
  private static final int MOST = 400;

  private final Messages messages;
  private final VBox lines = new VBox();

  Comparison(Messages messages) {
    this.messages = messages;
    getStyleClass().add("note-comparison");
    lines.getStyleClass().add("note-comparison-lines");
    setContent(lines);
    setFitToWidth(true);
    setHbarPolicy(ScrollBarPolicy.NEVER);
    setAccessibleText(messages.text("note-editor.compare"));
  }

  void show(String inFile, String mine) {
    List<LineDiff.Line> found =
        LineDiff.between(SourceText.of(inFile), SourceText.of(mine)).withContext(CONTEXT).lines();
    lines.getChildren().clear();
    lines
        .getChildren()
        .addAll(
            legend("- ", "note-editor.compare.file", "note-line-file"),
            legend("+ ", "note-editor.compare.mine", "note-line-mine"));
    found.stream().limit(MOST).forEach(line -> lines.getChildren().add(line(line)));
    if (found.size() > MOST) {
      lines
          .getChildren()
          .add(
              label(messages.count("capture.preview.more", found.size() - MOST), "note-line-more"));
    }
    setVvalue(0);
  }

  private Label legend(String sign, String key, String styleClass) {
    return label(sign + messages.text(key), styleClass);
  }

  private Label line(LineDiff.Line line) {
    String text = line.text().replaceFirst("\r?\n$", "").replace("\t", "    ");
    Label label =
        switch (line.kind()) {
          case KEPT -> label("  " + text, "note-line-kept");
          case REMOVED -> label("- " + text, "note-line-file");
          case ADDED -> label("+ " + text, "note-line-mine");
        };
    label.getStyleClass().add("source-text");
    label.setAccessibleRole(AccessibleRole.TEXT);
    switch (line.kind()) {
      case KEPT -> label.setAccessibleText(text);
      case REMOVED ->
          label.setAccessibleText(messages.text("note-editor.compare.file") + ": " + text);
      case ADDED ->
          label.setAccessibleText(messages.text("note-editor.compare.mine") + ": " + text);
    }
    return label;
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMaxWidth(Double.MAX_VALUE);
    label.setMinHeight(USE_PREF_SIZE);
    label.setMnemonicParsing(false);
    return label;
  }
}
