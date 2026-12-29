package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.orgcore.edit.LineDiff;

/** Shows what one change does to its file, or several, one at a time. Escape closes it. */
public final class ChangeSheet extends VBox {
  /**
   * What is said of one change.
   *
   * @param about the file and the name of the change
   * @param facts lines above the difference
   * @param remark what the user must know of it; may be empty
   * @param diff empty if nobody has it any more
   */
  public record Page(String about, List<String> facts, String remark, Optional<LineDiff> diff) {
    public Page {
      facts = List.copyOf(facts);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Page[facts=" + facts.size() + "]";
    }
  }

  private final Messages messages;
  private final String noDiff;
  private final Label heading;
  private final Label about = label("sheet-question");
  private final Label facts = label("change-facts");
  private final Label remark = label("change-remark");
  private final DiffView diff;
  private final Button previous;
  private final Button next;
  private final Label place = new Label();
  private final List<Page> pages = new ArrayList<>();
  private int shown;

  /**
   * @param noDiff what to say of a change without a difference
   * @param close called when the user is done
   */
  public ChangeSheet(Messages messages, String title, String noDiff, Page first, Runnable close) {
    this.messages = messages;
    this.noDiff = noDiff;
    getStyleClass().addAll("sheet", "wide-sheet");
    heading = label("sheet-title");
    heading.setText(title);
    diff = new DiffView(messages);
    VBox.setVgrow(diff, Priority.ALWAYS);
    Button done = new Button(messages.text("sheet.close"));
    done.getStyleClass().add("primary-button");
    done.setOnAction(_ -> close.run());
    previous = new Button(messages.text("change.previous"));
    previous.setOnAction(_ -> show(shown - 1));
    next = new Button(messages.text("change.next"));
    next.setOnAction(_ -> show(shown + 1));
    place.getStyleClass().add("change-place");
    FlowPane actions = new FlowPane(done, previous, next, place);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(heading, about, facts, remark, diff, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            close.run();
          }
        });
    pages.add(first);
    show(0);
  }

  /** Adds a change after the others; the one that is shown stays. */
  public void add(Page page) {
    pages.add(page);
    showPlace();
  }

  public List<Page> pages() {
    return List.copyOf(pages);
  }

  public DiffView diff() {
    return diff;
  }

  @Override
  public void requestFocus() {
    diff.requestFocus();
  }

  private void show(int index) {
    shown = index;
    Page page = pages.get(index);
    set(about, page.about());
    set(facts, String.join("\n", page.facts()));
    set(remark, page.remark());
    page.diff().ifPresentOrElse(diff::show, () -> diff.showText(noDiff));
    showPlace();
  }

  private void showPlace() {
    boolean several = pages.size() > 1;
    previous.setDisable(shown == 0);
    next.setDisable(shown == pages.size() - 1);
    place.setText(
        messages.text("change.place", messages.whole(shown + 1L), messages.whole(pages.size())));
    for (Labeled node : List.of(previous, next, place)) {
      node.setVisible(several);
      node.setManaged(several);
    }
  }

  private static void set(Label label, String text) {
    label.setText(text);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }

  private static Label label(String styleClass) {
    Label label = new Label();
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }
}
