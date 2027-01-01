package orgami.app.shell;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.SubscriptionWords;
import orgami.app.model.SubscriptionWords.Trouble;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.SystemCalendar.State;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Says which calendars by address are not read, and why (DEC-052): one notice for all of them,
 * there as long as the trouble is. Their names go to the screen only.
 */
final class SubscriptionNotice implements SourceNotice {
  private static final Log LOG = Log.of(SubscriptionNotice.class);

  private final MainWindow window;
  private final Messages messages;
  private final AddressCalendar calendar;
  private final Clock clock;
  private final Runnable tryAgain;
  private final ReadOnlyStringWrapper words = new ReadOnlyStringWrapper(this, "words", "");
  private final ReadOnlyObjectWrapper<List<SubscribedCalendar>> subscriptions =
      new ReadOnlyObjectWrapper<>(this, "subscriptions", List.of());

  private Optional<Trouble> told = Optional.empty();

  /**
   * @param clock tells how long ago an address was reached
   * @param tryAgain asks every address
   */
  SubscriptionNotice(
      MainWindow window,
      Messages messages,
      AddressCalendar calendar,
      Clock clock,
      Runnable tryAgain) {
    this.window = window;
    this.messages = messages;
    this.calendar = calendar;
    this.clock = clock;
    this.tryAgain = tryAgain;
  }

  /** How each stood when it was told last; none while the source is off. */
  ReadOnlyObjectProperty<List<SubscribedCalendar>> subscriptionsProperty() {
    return subscriptions.getReadOnlyProperty();
  }

  @Override
  public void tell(State state, Runnable ask) {
    subscriptions.set(state == State.OFF ? List.of() : calendar.subscriptions());
    look();
  }

  @Override
  public ReadOnlyStringProperty words() {
    return words.getReadOnlyProperty();
  }

  /** Says what there is to say now: a trouble may come with time alone. */
  void look() {
    List<SubscribedCalendar> all = subscriptions.get();
    SubscriptionWords now =
        new SubscriptionWords(messages, ZoneId.systemDefault(), clock.instant());
    Optional<Trouble> trouble = now.trouble(all);
    words.set(
        all.isEmpty()
            ? ""
            : now.summary(all) + trouble.map(one -> " " + one.title() + ".").orElse(""));
    if (trouble.equals(told)) {
      return;
    }
    told = trouble;
    window.banners().clear(Banner.Subject.Kind.CALENDAR_SUBSCRIPTIONS);
    trouble.ifPresent(this::show);
  }

  private void show(Trouble trouble) {
    LOG.warning("Calendars by address that are not read: {0}", LogValue.number(trouble.count()));
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.WARNING,
                Banner.Subject.of(Banner.Subject.Kind.CALENDAR_SUBSCRIPTIONS),
                trouble.title(),
                trouble.text(),
                // It stays: if the address fails again, nothing has changed.
                List.of(new Banner.Action(messages.text("presence.try-again"), tryAgain, true))));
  }
}
