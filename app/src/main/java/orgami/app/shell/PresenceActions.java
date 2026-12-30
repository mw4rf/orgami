package orgami.app.shell;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.util.Duration;
import orgami.app.command.CommandId;
import orgami.app.command.Shortcuts;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.TodayMenu;
import orgami.app.platform.GlobalShortcut;
import orgami.app.platform.NativePart;
import orgami.app.platform.NativeTrials;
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
 * the window works without it. What ended the application the last time is not called ({@link
 * NativeTrials}). Used on the JavaFX Application Thread.
 */
final class PresenceActions {
  private static final Log LOG = Log.of(PresenceActions.class);

  /** How long the system has to draw the item before its menu is made again. */
  private static final Duration SETTLING = Duration.seconds(1);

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
  private final NativeTrials trials;
  private final Consumer<EntryInfo> goTo;
  private final Background.Slot menuSlot;
  private final Background.Slot shortcutSlot;

  /** What the menu has, or will have in a moment; null while there is none. */
  private Source source;

  private final Installation menu =
      new Installation(NativePart.MENU_BAR_ITEM, "menu", this::beginMenu);
  private final Installation captureKeys =
      new Installation(NativePart.CAPTURE_SHORTCUT, "shortcut", this::setShortcut);

  /** Runs until the menu is made again; null while it does not run. */
  private PauseTransition settling;

  /** Whether the menu is made again after that. */
  private boolean rebuilt;

  /** The shortcut of the preferences that was dealt with last. */
  private Optional<String> shortcut = Optional.empty();

  /** The same, if it can serve. */
  private Optional<GlobalShortcut> keys = Optional.empty();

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
      NativeTrials trials,
      Consumer<EntryInfo> goTo) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.presence = presence;
    this.trials = trials;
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
    followShortcut(preferences.globalCaptureShortcut(), state);
  }

  // --- The menu --------------------------------------------------------------

  private void followMenu(boolean wanted, SessionState state) {
    if (!wanted) {
      source = null;
      menuSlot.cancel();
      menu.remove(presence::hideMenu);
      return;
    }
    if (menu.isMissing(state)) {
      menu.install(false);
    }
    Source now = Source.of(state);
    if (menu.isInstalled() && !now.isSame(source)) {
      source = now;
      showMenu(now, state);
    }
  }

  private void beginMenu() {
    rebuilt = false;
    if (settling != null) {
      settling.stop();
      settling = null;
    }
    follow();
  }

  private void showMenu(Source now, SessionState state) {
    menuSlot.submit(
        () -> {
          trials.call(menu.part, presence::prepare);
          return now.ready()
              ? Optional.of(TodayMenu.of(state, messages))
              : Optional.<TodayMenu>empty();
        },
        today -> {
          if (menu.call(() -> presence.showMenu(lines(today)))) {
            survive();
          }
        },
        menu::fail);
  }

  /**
   * The menu was given its lines. The system draws the item later, on its own: the trial ends with
   * a menu that is made again after a while.
   */
  private void survive() {
    if (rebuilt) {
      trials.end(menu.part);
    } else if (settling == null) {
      settling = new PauseTransition(SETTLING);
      settling.setOnFinished(_ -> {
        settling = null;
        if (menu.isInstalled()) {
          rebuilt = true;
          source = null;
          follow();
        }
      });
      settling.play();
    }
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
    attempt(Common.FRONT, presence::bringToFront);
    Stage stage = window.stage();
    stage.setIconified(false);
    stage.toFront();
    stage.requestFocus();
    if (!window.sheets().openProperty().get()) {
      then.run();
    }
  }

  // --- The shortcut ----------------------------------------------------------

  private void followShortcut(Optional<String> wanted, SessionState state) {
    if (wanted.equals(shortcut)) {
      if (keys.isPresent() && captureKeys.isMissing(state)) {
        captureKeys.install(false);
      }
      return;
    }
    shortcut = wanted;
    keys = Optional.empty();
    shortcutSlot.cancel();
    captureKeys.remove(presence::removeShortcut);
    if (wanted.isEmpty()) {
      return;
    }
    keys = Shortcuts.parse(wanted.get()).flatMap(GlobalShortcut::of);
    if (keys.isEmpty()) {
      tell(
          Banner.Tone.WARNING,
          "presence.shortcut-invalid",
          "presence.shortcut-invalid.text",
          List.of());
      return;
    }
    captureKeys.install(false);
  }

  private void setShortcut() {
    GlobalShortcut wanted = keys.orElseThrow();
    shortcutSlot.submit(
        () -> {
          trials.call(captureKeys.part, presence::prepare);
          return wanted;
        },
        found -> {
          if (captureKeys.call(
              () -> presence.setShortcut(found, () -> runInFront(CommandId.CAPTURE)))) {
            trials.end(captureKeys.part);
          }
        },
        captureKeys::fail);
  }

  // --- Both ------------------------------------------------------------------

  /** What is asked of the system for no part of its own, for the log. */
  private enum Common {
    FRONT,
    END
  }

  /** Where a part is on its way to the system. */
  private enum Step {
    OFF,
    /** Not installed as nothing may be recorded in a dry run. */
    HELD,
    /** Waits for the record of its trial. */
    ASKED,
    INSTALLED,
    FAILED
  }

  /** One of the two parts. */
  private final class Installation {
    private final NativePart part;

    /** Its name in the keys of its texts. */
    private final String name;

    /** Calls the system for the first time. */
    private final Runnable begin;

    private Step step = Step.OFF;

    /** Tells an answer that nobody waits for any more. */
    private int request;

    Installation(NativePart part, String name, Runnable begin) {
      this.part = part;
      this.name = name;
      this.begin = begin;
    }

    /** Whether it is to be installed, now that it is wanted. */
    boolean isMissing(SessionState state) {
      return step == Step.OFF || step == Step.HELD && !state.preferences().safety().dryRun();
    }

    boolean isInstalled() {
      return step == Step.INSTALLED;
    }

    /**
     * Asks whether the part may be called, and calls it if so.
     *
     * @param again whether the user wants it although it has ended the application
     */
    void install(boolean again) {
      if (session.stateProperty().get().preferences().safety().dryRun()) {
        step = Step.HELD;
        tell(
            Banner.Tone.INFORMATION, "presence." + name + "-held", "presence.held.text", List.of());
        return;
      }
      step = Step.ASKED;
      int asked = ++request;
      trials.begin(
          part,
          again,
          verdict ->
              Platform.runLater(() -> {
                if (asked == request) {
                  follow(verdict);
                }
              }));
    }

    private void follow(NativeTrials.Verdict verdict) {
      switch (verdict) {
        case TRY -> {
          step = Step.INSTALLED;
          begin.run();
        }
        case ENDED_THE_APPLICATION -> {
          step = Step.FAILED;
          tell(
              Banner.Tone.WARNING,
              "presence." + name + "-ended",
              "presence.ended.text",
              List.of(new Banner.Action(messages.text("presence.try-again"), this::tryAgain)));
        }
        case NOT_RECORDED -> {
          step = Step.FAILED;
          tellFailure();
        }
      }
    }

    private void tryAgain() {
      if (step == Step.FAILED && !closed) {
        install(true);
      }
    }

    /** Calls the system; what it refuses ends the part. Returns whether it went well. */
    boolean call(Runnable calls) {
      Optional<Throwable> failure = attempt(part, () -> trials.call(part, calls));
      failure.ifPresent(_ -> end());
      return failure.isEmpty();
    }

    /** Takes note of a failure on the way to the system. */
    void fail(Throwable failure) {
      log(part, failure);
      end();
    }

    /** What is there of the part goes: half of it, or an old menu, would be wrong. */
    private void end() {
      takeAway(part == NativePart.MENU_BAR_ITEM ? presence::hideMenu : presence::removeShortcut);
      step = Step.FAILED;
      source = part == NativePart.MENU_BAR_ITEM ? null : source;
      tellFailure();
    }

    /** Takes the part away because it is not wanted any more. */
    void remove(Runnable calls) {
      request++;
      if (step == Step.INSTALLED) {
        takeAway(calls);
      } else if (step == Step.ASKED) {
        trials.end(part);
      }
      step = Step.OFF;
    }

    private void takeAway(Runnable calls) {
      attempt(part, () -> trials.call(part, calls));
      // A failure that Java sees has not ended the application.
      trials.end(part);
    }

    private void tellFailure() {
      tell(Banner.Tone.WARNING, "presence." + name + "-failed", "presence.failed.text", List.of());
    }
  }

  private void close() {
    if (!closed) {
      closed = true;
      menu.request++;
      captureKeys.request++;
      menuSlot.cancel();
      shortcutSlot.cancel();
      attempt(
          Common.END,
          () -> trials.call(menu.part, () -> trials.call(captureKeys.part, presence::close)));
      trials.end(menu.part);
      trials.end(captureKeys.part);
    }
  }

  /**
   * Calls the system. Whatever goes wrong there, an error of the class loader included, is not to
   * stop the application.
   */
  private static Optional<Throwable> attempt(Enum<?> what, Runnable call) {
    try {
      call.run();
      return Optional.empty();
    } catch (RuntimeException | Error e) {
      log(what, e);
      return Optional.of(e);
    }
  }

  private static void log(Enum<?> what, Throwable failure) {
    LOG.warning("The system refused {0}: {1}", LogValue.code(what), LogValue.trace(failure));
  }

  private void tell(Banner.Tone tone, String title, String text, List<Banner.Action> actions) {
    window
        .banners()
        .show(
            new Banner(
                tone,
                new Banner.Subject(Banner.Subject.Kind.PRESENCE, Optional.empty(), title),
                messages.text(title),
                messages.text(text),
                actions));
  }
}
