package orgami.app.history;

import java.util.Optional;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.note.LinkCommands;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.orgcore.text.Span;

/**
 * A version of a note that is not in the files any more, so that it has no page: its text, to be
 * read and copied. Nothing changes it. Escape closes it.
 */
public final class VersionSheet extends VBox {
  private final OrgEditor reader;
  private final Label nothing = new Label();
  private final Button done;

  /**
   * @param title the name of the note
   * @param explanation which version it is
   * @param links what follows the links of the text
   */
  public VersionSheet(
      String title, String explanation, Messages messages, LinkCommands links, Runnable close) {
    getStyleClass().addAll("sheet", "wide-sheet", "version-sheet");
    Label heading = new Label(title);
    heading.getStyleClass().add("sheet-title");
    Label text = new Label(explanation);
    text.getStyleClass().add("sheet-text");
    nothing.getStyleClass().add("sheet-text");
    for (Label label : new Label[] {heading, text, nothing}) {
      label.setWrapText(true);
      label.setMinHeight(USE_PREF_SIZE);
    }
    reader = OrgEditor.reader(messages);
    reader.setLinks(links);
    reader.setSource();
    reader.setOnClose(close);
    VBox.setVgrow(reader.node(), Priority.ALWAYS);
    done = new Button(messages.text("sheet.close"));
    done.getStyleClass().add("primary-button");
    done.setOnAction(_ -> close.run());
    FlowPane actions = new FlowPane(done);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(heading, text, nothing, reader.node(), actions);
    showNothing("");
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            close.run();
          }
        });
  }

  /**
   * Shows the text.
   *
   * @param sight what to select in it
   */
  public void show(Passage version, SessionState state, Optional<Span> sight) {
    boolean hadFocus = done.isFocused();
    set(nothing, false);
    reader.node().setVisible(true);
    reader.node().setManaged(true);
    reader.open(version, state);
    sight.ifPresent(reader::select);
    if (hadFocus) {
      reader.requestFocus();
    }
  }

  /** Says why there is no text. */
  public void showNothing(String why) {
    reader.node().setVisible(false);
    reader.node().setManaged(false);
    nothing.setText(why);
    set(nothing, !why.isEmpty());
  }

  private static void set(Label label, boolean shown) {
    label.setVisible(shown);
    label.setManaged(shown);
  }

  /** The editor of the text, which can change nothing. */
  public OrgEditor reader() {
    return reader;
  }

  @Override
  public void requestFocus() {
    if (reader.node().isVisible()) {
      reader.requestFocus();
    } else {
      done.requestFocus();
    }
  }
}
