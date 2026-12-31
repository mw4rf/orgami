package orgami.app.shell;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.NewRepositorySheet;
import orgami.app.i18n.Messages;
import orgami.app.session.ConnectionState;
import orgami.app.session.Session;
import orgami.engine.preferences.GitPreferences;

/**
 * The commands about the connection with the remote: its check, which exists while {@code
 * git.enabled} is set, and a repository made here, which exists once a check has found none. Used
 * on the JavaFX Application Thread.
 */
final class ConnectionActions {
  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final BooleanProperty enabled = new SimpleBooleanProperty();
  private final BooleanProperty mayCreate = new SimpleBooleanProperty();

  /**
   * @param ready whether a folder is open
   * @param showCheck shows where the lines of the check are, and starts it
   */
  ConnectionActions(
      MainWindow window,
      Session session,
      Messages messages,
      ObservableBooleanValue ready,
      Runnable showCheck) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    Commands commands = window.commands();
    commands.presentWhile(CommandId.CHECK_CONNECTION, enabled);
    commands.presentWhile(CommandId.CREATE_REPOSITORY, mayCreate);
    commands.on(
        CommandId.CHECK_CONNECTION, showCheck, ready, messages.text("palette.reason.no-folder"));
    BooleanBinding noSheet = window.sheets().openProperty().not();
    commands.on(
        CommandId.CREATE_REPOSITORY,
        this::openSheet,
        Bindings.and(ready, noSheet),
        messages.text("palette.reason.sheet"));
    session.stateProperty().subscribe(_ -> follow());
    session.connectionProperty().subscribe(_ -> follow());
  }

  private void follow() {
    GitPreferences git = git();
    ConnectionState connection = session.connectionProperty().get();
    enabled.set(git.enabled());
    mayCreate.set(git.enabled() && connection.mayCreate(git));
  }

  private GitPreferences git() {
    return session.stateProperty().get().preferences().git();
  }

  private void openSheet() {
    NewRepositorySheet[] sheet = new NewRepositorySheet[1];
    sheet[0] =
        new NewRepositorySheet(
            messages,
            git().repository(),
            session::createRepository,
            () -> window.sheets().close(sheet[0]));
    window.sheets().open(sheet[0]);
  }
}
