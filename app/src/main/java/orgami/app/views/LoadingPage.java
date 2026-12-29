package orgami.app.views;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.session.SessionState.Loading;

/** What the content shows while the files are read for the first time. */
public final class LoadingPage {
  private final Messages messages;
  private final Label files = new Label();
  private final ProgressBar bar = new ProgressBar();
  private final MessagePane pane;

  public LoadingPage(Messages messages) {
    this.messages = messages;
    bar.setAccessibleText(messages.text("loading.title"));
    files.getStyleClass().add("message-text");
    pane = new MessagePane(messages.text("loading.title"), "", bar, files);
  }

  public Node node() {
    return pane;
  }

  public void show(Loading loading) {
    boolean known = loading.total() > 0;
    // Without a number the bar would move by itself, at every frame, for a moment that is short.
    bar.setProgress(known ? (double) loading.read() / loading.total() : 0);
    files.setText(
        known
            ? messages.text(
                "loading.files", messages.whole(loading.read()), messages.whole(loading.total()))
            : "");
  }
}
