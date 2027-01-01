package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.command.CommandId;
import orgami.app.controls.SidebarView;
import orgami.app.history.Against;
import orgami.app.history.ChangeMarks;
import orgami.app.history.ChangesFolder;
import orgami.app.history.ChangesPage;
import orgami.app.history.ChangesPeriod;
import orgami.app.history.ExchangeNews;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.note.OrgEditor;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.work.Background;
import orgami.engine.history.VersionId;
import orgami.engine.links.FileMove;

/**
 * The page of the changes in the window, with its command, which exists while {@code git.enabled}
 * is set; and what another machine brought: the notice, and the marks beside the notes until they
 * are opened. Used on the JavaFX Application Thread.
 */
final class ChangesActions {
  /** What the window does for it. */
  interface Host {
    /** Shows the page. */
    void show();

    /** What a note that is there is called. */
    String name(Path note);

    void open(Path note, VersionId version, Against from);

    void openNow(Path note, ChangeMarks.Since since);

    /** Makes an editor that changes no text, for the last text of a deleted note. */
    OrgEditor reader();

    /** Shows the notes that were deleted, with this one selected. */
    void showDeleted(Path note);

    void refuse(String text);
  }

  private final MainWindow window;
  private final Session session;
  private final ExchangeNews news;
  private final ChangesPage page;
  private final BooleanProperty enabled = new SimpleBooleanProperty();

  /**
   * @param lists have a mark beside the notes that another machine changed
   * @param ready whether a folder is open
   */
  ChangesActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      List<SidebarView> lists,
      ObservableBooleanValue ready,
      Host host) {
    this.window = window;
    this.session = session;
    this.news =
        new ExchangeNews(
            window.receivedProperty(),
            background,
            notes ->
                window
                    .banners()
                    .show(
                        new Banner(
                            Banner.Tone.INFORMATION,
                            Banner.Subject.of(Banner.Subject.Kind.CHANGES),
                            messages.count("changes.received", notes),
                            "",
                            List.of(
                                new Banner.Action(
                                    messages.text("changes.received.show"),
                                    () -> {
                                      page().setPeriod(new ChangesPeriod.SinceExchange());
                                      host.show();
                                    })))));
    this.page =
        new ChangesPage(
            messages,
            background,
            news,
            new ChangesPage.Host() {
              @Override
              public Optional<ChangesFolder> folder() {
                return ChangesActions.this.folder(state());
              }

              @Override
              public SessionState state() {
                return session.stateProperty().get();
              }

              @Override
              public String name(Path note) {
                return host.name(note);
              }

              @Override
              public void open(Path note, VersionId version, Against from) {
                host.open(note, version, from);
              }

              @Override
              public void openNow(Path note, ChangeMarks.Since since) {
                host.openNow(note, since);
              }

              @Override
              public OrgEditor reader() {
                return host.reader();
              }

              @Override
              public void showDeleted(Path note) {
                host.showDeleted(note);
              }

              @Override
              public void refuse(String text) {
                host.refuse(text);
              }
            });
    session.setOnArrival(arrival -> news.received(arrival.before(), arrival.after()));
    news.unopenedProperty().subscribe(files -> lists.forEach(list -> list.setNews(files)));
    window.commands().presentWhile(CommandId.SHOW_CHANGES, enabled);
    window
        .commands()
        .on(
            CommandId.SHOW_CHANGES,
            host::show,
            Bindings.and(ready, enabled),
            messages.text("palette.reason.no-folder"));
  }

  /** Shows the page in the present state. What its notice tells is there to be seen then. */
  void show() {
    page.show();
    if (page.isSinceExchange()) {
      window.banners().clear(Banner.Subject.Kind.CHANGES);
    }
  }

  ChangesPage page() {
    return page;
  }

  /** What another machine brought; the session tells it of each exchange. */
  ExchangeNews news() {
    return news;
  }

  /** Whether changes are exchanged at all; without, there is no page. */
  boolean isEnabled() {
    return enabled.get();
  }

  private Optional<ChangesFolder> folder(SessionState state) {
    return state.phase() instanceof Ready && state.preferences().git().enabled()
        ? session
            .history()
            .map(access ->
                ChangesFolder.of(state, access.git(), session.home(), session.clock().getZone()))
        : Optional.empty();
  }

  void follow(SessionState state) {
    enabled.set(state.preferences().git().enabled());
    Optional<ChangesFolder> folder = folder(state);
    // What is known stays while the files are read again.
    if (folder.isPresent() || !enabled.get()) {
      news.follow(folder);
    }
  }

  /** The files whose text the user has in sight. */
  void setInSight(Set<Path> files) {
    news.setInSight(files);
  }

  void moved(FileMove move) {
    news.moved(move::follow);
  }
}
