package orgami.app.views;

import java.util.List;
import java.util.function.Consumer;
import javafx.scene.Node;
import orgami.app.controls.DiagnosticsPanel;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.Findings;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.store.Log;
import orgami.store.LogValue;

/** The page of what is worth knowing about the files. Used on the JavaFX Application Thread. */
public final class DiagnosticsPage {
  private static final Log LOG = Log.of(DiagnosticsPage.class);

  private final Messages messages;
  private final Background.Slot slot;
  private final DiagnosticsPanel panel;

  /**
   * @param follow goes to the place of a finding
   */
  public DiagnosticsPage(
      Background background, Messages messages, Consumer<Findings.Target> follow) {
    this.messages = messages;
    this.slot = background.slot();
    this.panel = new DiagnosticsPanel(messages);
    panel.setOnChoose(follow);
  }

  public Node node() {
    return panel;
  }

  public DiagnosticsPanel panel() {
    return panel;
  }

  /**
   * Shows the findings of a state, and the changes that were not made. The former ones stay until
   * these are ready.
   */
  public void show(SessionState state, List<Banner> kept) {
    slot.submit(
        () -> Findings.of(state, kept, messages, reason -> ReadOnlyTexts.text(reason, messages)),
        panel::show,
        failure ->
            LOG.error("The list of the findings could not be made: {0}", LogValue.type(failure)));
  }
}
