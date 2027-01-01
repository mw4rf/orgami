package orgami.app.views.settings;

import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;

/** Says why a settings file cannot be imported. Nothing was changed. Enter and Escape close it. */
public final class RefusalSheet extends VBox {
  private final Button close;

  /**
   * @param problems the errors of the preferences, if they are the reason
   */
  public RefusalSheet(
      Messages messages,
      SettingsTexts texts,
      Phrase why,
      List<PreferenceProblem> problems,
      Runnable closed) {
    getStyleClass().addAll("sheet", "settings-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    setMinHeight(0);
    Label title = ImportReview.label(messages.text("settings.refused.title"), "sheet-title");
    Label reason = ImportReview.label(texts.sentence(why), "sheet-question");
    getChildren().addAll(title, reason);
    if (!problems.isEmpty()) {
      VBox lines = new VBox();
      lines.getStyleClass().add("settings-lines");
      problems.forEach(problem ->
          lines.getChildren().add(ImportReview.label(texts.problem(problem), "sheet-text")));
      getChildren().add(new SheetScroll(lines));
    }
    close = new Button(messages.text("sheet.close"));
    close.getStyleClass().add("primary-button");
    // With the button, a screen reader says the reason, which never has the focus.
    close.setAccessibleHelp(title.getText() + ". " + reason.getText());
    close.setOnAction(_ -> closed.run());
    FlowPane actions = new FlowPane(close);
    actions.getStyleClass().add("sheet-actions");
    actions.setMinHeight(USE_PREF_SIZE);
    getChildren().add(actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE || event.getCode() == KeyCode.ENTER) {
            event.consume();
            closed.run();
          }
        });
  }

  @Override
  public void requestFocus() {
    close.requestFocus();
  }
}
