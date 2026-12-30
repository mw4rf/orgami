package orgami.app.shell;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.stage.Stage;
import orgami.app.command.CommandId;
import orgami.app.command.Shortcuts;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.TodayMenu;
import orgami.app.platform.GlobalShortcut;
import orgami.app.platform.SystemPresence;
import orgami.app.platform.SystemPresence.Line;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.SessionState.Starting;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.Preferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The item in the menu bar, with the agenda of today, and the shortcut that captures from every
 * application (DEC-033). Both follow the preferences and the files as long as the window is shown,
 * and go with it. What the system refuses is said once and left alone until the preference changes:
 * the window works without it. Used on the JavaFX Application Thread.
 */
final class PresenceActions {
  private static final Log LOG = Log.of(PresenceActions.class);

  /** What can fail, for the log and for the notice. */
  private enum Part {
    MENU,
    SHORTCUT,
    FRONT,
    END
  }

  /** What the menu was made of: another state may have the same. */
  private record Source(
      boolean ready, WorkspaceContent content, Preferences preferences, LocalDate today) {
    static Source of(SessionState state) {
      return new Source(
          state.phase() instanceof Ready, state.content(), state.preferences(), state.today());
    }

    boolean isSame(Source other) {
      return other != null
          && ready == other.ready
          && (!ready
              || content == other.content
                  && preferences == other.preferences
                  && today.equals(other.today));
    }
  }

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final SystemPresence presence;
  private final Consumer<EntryInfo> goTo;
  private final Background.Slot menuSlot;
  private final Background.Slot shortcutSlot;

  /** What the menu has, or will have in a moment; null while there is none. */
  private Source source;

  private boolean menuFailed;

  /** The shortcut of the preferences that was dealt with last. */
  private Optional<String> shortcut = Optional.empty();

  /** Whether the system may have the shortcut. */
  private boolean registered;

  private boolean closed;

  /**
   * @param goTo shows an entry in the window
   */
  PresenceActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      SystemPresence presence,
      Consumer<EntryInfo> goTo) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.presence = presence;
    this.goTo = goTo;
    this.menuSlot = background.slot();
    this.shortcutSlot = background.slot();
    session.stateProperty().addListener((_, _, _) -> follow());
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (showing) {
            follow();
          } else {
            close();
          }
        });
  }

  /** Nothing is done before the window is there: it does not wait for this. */
  private void follow() {
    SessionState state = session.stateProperty().get();
    if (closed || !window.stage().isShowing() || state.phase() instanceof Starting) {
      return;
    }
    InterfacePreferences preferences = state.preferences().ui();
    followMenu(preferences.menuBarItem(), state);
    followShortcut(preferences.globalCaptureShortcut());
  }

  // --- The menu --------------------------------------------------------------

  private void followMenu(boolean wanted, SessionState state) {
    if (!wanted) {
      menuFailed = false;
      if (source != null) {
        source = null;
        menuSlot.cancel();
        attempt(Part.MENU, presence::hideMenu);
      }
      return;
    }
    Source now = Source.of(state);
    if (menuFailed || now.isSame(source)) {
      return;
    }
    source = now;
    menuSlot.submit(
        () -> {
          presence.prepare();
          return now.ready()
              ? Optional.of(TodayMenu.of(state, messages))
              : Optional.<TodayMenu>empty();
        },
        today -> {
          Optional<Throwable> failure = attempt(Part.MENU, () -> presence.showMenu(lines(today)));
          if (failure.isPresent()) {
            endMenu();
          }
        },
        failure -> {
          log(Part.MENU, failure);
          endMenu();
        });
  }

  /** What is there of the item goes too: a menu that does not follow the files is wrong. */
  private void endMenu() {
    source = null;
    menuFailed = true;
    attempt(Part.MENU, presence::hideMenu);
    tell("presence.menu-failed", "presence.failed.text");
  }

  private List<Line> lines(Optional<TodayMenu> today) {
    List<Line> lines = new ArrayList<>();
    today.ifPresent(menu -> {
      lines.add(new Line(menu.title(), Optional.empty()));
      menu.lines()
          .forEach(line -> lines.add(new Line(line.text(), Optional.of(() -> open(line.entry())))));
      if (menu.lines().isEmpty()) {
        lines.add(new Line(messages.text("presence.empty"), Optional.empty()));
      }
      menu.more()
          .ifPresent(
              more -> lines.add(new Line(more, Optional.of(() -> runInFront(CommandId.GO_TODAY)))));
      lines.add(Line.SEPARATOR);
    });
    lines.add(
        new Line(
            messages.text(CommandId.CAPTURE.messageKey()),
            Optional.of(() -> runInFront(CommandId.CAPTURE))));
    lines.add(new Line(messages.text("presence.show"), Optional.of(() -> showWindow(() -> {}))));
    return lines;
  }

  private void open(EntryInfo entry) {
    showWindow(() -> goTo.accept(entry));
  }

  /** A command that is not available does nothing; the window says why by what it shows. */
  private void runInFront(CommandId command) {
    showWindow(window.commands().get(command)::run);
  }

  /**
   * Brings the window to the front, then does something in it. A sheet is answered first: what is
   * behind it stays.
   */
  private void showWindow(Runnable then) {
    attempt(Part.FRONT, presence::bringToFront);
    Stage stage = window.stage();
    stage.setIconified(false);
    stage.toFront();
    stage.requestFocus();
    if (!window.sheets().openProperty().get()) {
      then.run();
    }
  }

  // --- The shortcut ----------------------------------------------------------

  private void followShortcut(Optional<String> wanted) {
    if (wanted.equals(shortcut)) {
      return;
    }
    shortcut = wanted;
    shortcutSlot.cancel();
    if (registered) {
      registered = false;
      attempt(Part.SHORTCUT, presence::removeShortcut);
    }
    if (wanted.isEmpty()) {
      return;
    }
    Optional<GlobalShortcut> keys = Shortcuts.parse(wanted.get()).flatMap(GlobalShortcut::of);
    if (keys.isEmpty()) {
      tell("presence.shortcut-invalid", "presence.shortcut-invalid.text");
      return;
    }
    shortcutSlot.submit(
        () -> {
          presence.prepare();
          return keys.get();
        },
        found -> {
          registered = true;
          Optional<Throwable> failure =
              attempt(
                  Part.SHORTCUT,
                  () -> presence.setShortcut(found, () -> runInFront(CommandId.CAPTURE)));
          if (failure.isPresent()) {
            endShortcut();
          }
        },
        failure -> {
          log(Part.SHORTCUT, failure);
          endShortcut();
        });
  }

  private void endShortcut() {
    registered = false;
    attempt(Part.SHORTCUT, presence::removeShortcut);
    tell("presence.shortcut-failed", "presence.failed.text");
  }

  // --- Both ------------------------------------------------------------------

  private void close() {
    if (!closed) {
      closed = true;
      menuSlot.cancel();
      shortcutSlot.cancel();
      attempt(Part.END, presence::close);
    }
  }

  /**
   * Calls the system. Whatever goes wrong there, an error of the class loader included, is not to
   * stop the application.
   */
  private static Optional<Throwable> attempt(Part part, Runnable call) {
    try {
      call.run();
      return Optional.empty();
    } catch (RuntimeException | Error e) {
      log(part, e);
      return Optional.of(e);
    }
  }

  private static void log(Part part, Throwable failure) {
    LOG.warning("The system refused {0}: {1}", LogValue.code(part), LogValue.trace(failure));
  }

  private void tell(String title, String text) {
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.WARNING,
                new Banner.Subject(Banner.Subject.Kind.PRESENCE, Optional.empty(), title),
                messages.text(title),
                messages.text(text),
                List.of()));
  }
}
