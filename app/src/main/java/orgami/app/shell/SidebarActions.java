package orgami.app.shell;

import java.util.function.Consumer;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.model.SidebarModel;
import orgami.app.session.FilesOnDisk;
import orgami.app.session.SessionState;
import orgami.app.work.Background;

/**
 * Makes what the sidebar shows, and makes it again when the files or the preferences change. Used
 * on the JavaFX Application Thread.
 */
final class SidebarActions {
  /** What was made, with what was found on the disk for it. */
  private record Made(FilesOnDisk disk, SidebarModel model) {}

  private final Messages messages;
  private final SidebarView sidebar;
  private final Consumer<SidebarModel> onShown;
  private final Consumer<Throwable> onFailure;
  private final Background.Slot counting;
  private final Background.Slot looking;
  private SessionState state;

  /** What the sidebar was made with; null before that. */
  private FilesOnDisk disk;

  /**
   * @param onShown called each time that the sidebar shows something else
   */
  SidebarActions(
      Background background,
      Messages messages,
      SidebarView sidebar,
      Consumer<SidebarModel> onShown,
      Consumer<Throwable> onFailure) {
    this.messages = messages;
    this.sidebar = sidebar;
    this.onShown = onShown;
    this.onFailure = onFailure;
    this.counting = background.slot();
    this.looking = background.slot();
  }

  /** Makes the sidebar of a state whose files are read. */
  void follow(SessionState state) {
    this.state = state;
    count();
  }

  /** Makes nothing more until there are files again. */
  void cancel() {
    state = null;
    counting.cancel();
    looking.cancel();
  }

  /** Looks for what the workspace does not tell, such as a new folder without files. */
  void lookAgain() {
    if (state == null || disk == null) {
      return;
    }
    SessionState seen = state;
    looking.submit(
        () -> FilesOnDisk.look(seen),
        found -> {
          if (!found.equals(disk)) {
            count();
          }
        },
        onFailure);
  }

  private void count() {
    SessionState counted = state;
    counting.submit(
        () -> {
          FilesOnDisk found = FilesOnDisk.look(counted);
          return new Made(found, SidebarModel.of(counted, found, messages));
        },
        made -> {
          disk = made.disk();
          sidebar.show(made.model());
          onShown.accept(made.model());
        },
        onFailure);
  }
}
