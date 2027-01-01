package orgami.app.views.preferences;

import javafx.scene.Node;
import javafx.scene.control.Button;
import orgami.app.controls.CalendarCheckPane;
import orgami.app.i18n.Messages;

/** The check of the other calendars on their page. */
final class CalendarCheckSection implements Section {
  private final CalendarCheckPane pane;

  CalendarCheckSection(CalendarCheckPane.Source source, Messages messages) {
    pane = new CalendarCheckPane(source, messages);
  }

  @Override
  public Node node() {
    return pane.node();
  }

  /** The button that runs it. */
  Button button() {
    return pane.startButton();
  }

  /** Runs it, unless it runs. */
  void start() {
    pane.start();
  }

  /** It follows the check, and nothing of the file. */
  @Override
  public void refresh() {}

  @Override
  public void close() {
    pane.close();
  }
}
