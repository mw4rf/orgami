package orgami.app.shell;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.css.PseudoClass;
import javafx.scene.control.Hyperlink;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.session.ReminderState;
import orgami.app.session.ReminderState.Due;
import orgami.app.session.Session;
import orgami.app.views.ReminderSheet;
import orgami.app.views.ReminderTexts;
import orgami.engine.index.EntryInfo;
import orgami.engine.reminders.ReminderId;

/**
 * The reminders in the window. A new one opens a banner, one for all of them, which does not take
 * the keyboard, unless the preferences want none. How many there are stays in the status bar until
 * each is dismissed, and the command opens their list. Without a rule in the preferences there is
 * nothing of this. Used on the JavaFX Application Thread.
 */
final class ReminderActions {
  private static final PseudoClass WRONG = PseudoClass.getPseudoClass("wrong");

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final ReminderTexts texts;
  private final Consumer<EntryInfo> goTo;
  private final Hyperlink indicator = new Hyperlink();
  private final BooleanProperty enabled = new SimpleBooleanProperty();

  /** Those that were due the last time. */
  private Set<ReminderId> known = Set.of();

  /** Null while it is closed. */
  private ReminderSheet sheet;

  /**
   * @param ready whether a folder is open
   * @param goTo shows an entry where it is in its file
   */
  ReminderActions(
      MainWindow window,
      Session session,
      Messages messages,
      ObservableBooleanValue ready,
      Consumer<EntryInfo> goTo) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.texts = new ReminderTexts(messages);
    this.goTo = goTo;
    indicator.getStyleClass().add("reminder-indicator");
    indicator.setMnemonicParsing(false);
    indicator.setMinWidth(0);
    indicator.setAccessibleHelp(messages.text(CommandId.SHOW_REMINDERS.messageKey()));
    indicator.setOnAction(_ -> {
      indicator.setVisited(false);
      run();
    });
    indicator.visibleProperty().bind(enabled.and(indicator.textProperty().isNotEmpty()));
    indicator.managedProperty().bind(indicator.visibleProperty());
    window.addStatus(indicator);

    window.commands().presentWhile(CommandId.SHOW_REMINDERS, enabled);
    window
        .commands()
        .on(
            CommandId.SHOW_REMINDERS,
            this::open,
            Bindings.and(ready, window.sheets().openProperty().not()),
            messages.text("palette.reason.reminders"));

    // The words of the dates change with the day.
    session.stateProperty().subscribe(_ -> show());
    session.remindersProperty().addListener((_, _, _) -> show());
  }

  private void run() {
    window.commands().get(CommandId.SHOW_REMINDERS).run();
  }

  private void show() {
    ReminderState state = session.remindersProperty().get();
    List<Due> due = state.due();
    enabled.set(!session.stateProperty().get().preferences().reminders().isEmpty());
    boolean wrong = due.isEmpty() && !state.problems().isEmpty();
    indicator.setText(
        wrong
            ? messages.count("reminders.bad-rules", state.problems().size())
            : due.isEmpty() ? "" : messages.count("reminders.due", due.size()));
    indicator.pseudoClassStateChanged(WRONG, wrong);

    Set<ReminderId> now = new HashSet<>();
    due.forEach(one -> now.add(one.reminder().id()));
    boolean fresh = !known.containsAll(now);
    known = now;
    if (sheet != null && enabled.get()) {
      sheet.show(state, today());
    } else {
      close();
      showBanner(due, fresh);
    }
  }

  private void showBanner(List<Due> due, boolean fresh) {
    if (due.isEmpty() || !session.stateProperty().get().preferences().notifications().banner()) {
      window.banners().clearReminder();
      return;
    }
    String text = texts.summary(due, today());
    Optional<Banner> shown =
        window.banners().banners().stream()
            .filter(banner -> banner.tone() == Banner.Tone.REMINDER)
            .findFirst();
    // One that the user has closed comes back for a new reminder only.
    if (fresh || shown.isPresent() && !shown.get().text().equals(text)) {
      window
          .banners()
          .show(
              new Banner(
                  Banner.Tone.REMINDER,
                  Banner.Subject.of(Banner.Subject.Kind.REMINDERS),
                  messages.text("reminders.title"),
                  text,
                  List.of(
                      new Banner.Action(
                          messages.text(CommandId.SHOW_REMINDERS.messageKey()), this::run),
                      new Banner.Action(
                          messages.text("reminders.dismiss-all"),
                          () -> dismiss(session.remindersProperty().get().due())))));
    }
  }

  private void open() {
    // The list says all that the banner does.
    window.banners().clearReminder();
    sheet =
        new ReminderSheet(
            messages,
            new ReminderSheet.Handler() {
              @Override
              public void open(Due due) {
                ReminderActions.this.close();
                goTo.accept(due.reminder().entry());
              }

              @Override
              public void dismiss(List<Due> due) {
                ReminderActions.this.dismiss(due);
              }

              @Override
              public void close() {
                ReminderActions.this.close();
              }
            });
    sheet.show(session.remindersProperty().get(), today());
    window.sheets().open(sheet);
  }

  private void close() {
    ReminderSheet open = sheet;
    sheet = null;
    if (open != null) {
      window.sheets().close(open);
    }
  }

  private void dismiss(List<Due> due) {
    session.dismissReminders(due.stream().map(one -> one.reminder().id()).toList());
  }

  private LocalDate today() {
    return session.stateProperty().get().today();
  }
}
