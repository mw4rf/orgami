package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Control;
import javafx.scene.control.Skin;
import orgami.app.i18n.Messages;

/**
 * A year as twelve small months (plan/UI.md §5), each day on a colour that says how many entries it
 * and holidays it has; the number itself, with the names of the holidays, is in its tooltip and in
 * its name for a screen reader. It shows a {@link YearModel} and remembers where the user is. A
 * click on a day, or Enter, asks to open it.
 *
 * <p>Keys: the arrows go by day and by week, Home and End to the ends of the week, with Command to
 * those of the year, Page Up and Down to the same day of the year before or after.
 */
public final class YearView extends Control {
  private final Messages messages;
  private final ReadOnlyObjectWrapper<YearModel> model =
      new ReadOnlyObjectWrapper<>(this, "model", YearModel.EMPTY);
  private final ReadOnlyObjectWrapper<Optional<LocalDate>> day =
      new ReadOnlyObjectWrapper<>(this, "day", Optional.empty());
  private Consumer<LocalDate> onDay = date -> {};
  private Consumer<LocalDate> onOtherYear = date -> {};

  /** A day of another year, whose model has been asked for. */
  private Optional<LocalDate> awaited = Optional.empty();

  public YearView(Messages messages) {
    this.messages = messages;
    getStyleClass().add("year-view");
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleHelp(messages.text("months.year.help"));
    setFocusTraversable(true);
    describe();
  }

  /**
   * Shows a year that is ready. If it is the one asked for with {@link #setOnOtherYear}, the user
   * is on the day asked for.
   */
  public void show(YearModel value) {
    Optional<LocalDate> arrived = awaited.filter(value::contains);
    Optional<LocalDate> next = arrived.or(() -> day.get().filter(value::contains));
    if (arrived.isPresent()) {
      awaited = Optional.empty();
    }
    model.set(value);
    day.set(next);
    describe();
  }

  public ReadOnlyObjectProperty<YearModel> modelProperty() {
    return model.getReadOnlyProperty();
  }

  /** Where the user is; nothing before the user has gone anywhere. */
  public ReadOnlyObjectProperty<Optional<LocalDate>> dayProperty() {
    return day.getReadOnlyProperty();
  }

  /** Goes to a day without opening it. Does nothing if it is not shown. */
  public void goTo(LocalDate date) {
    if (model.get().contains(date)) {
      moveTo(date);
    }
  }

  /** Goes to a day, for which another year is asked for if it is not one of this one. */
  void moveTo(LocalDate date) {
    if (model.get().contains(date)) {
      awaited = Optional.empty();
      day.set(Optional.of(date));
    } else {
      awaited = Optional.of(date);
      onOtherYear.accept(date);
    }
  }

  /** Returns the day from which the keyboard goes on: the one asked for if it is not there yet. */
  Optional<LocalDate> from() {
    return awaited.or(day::get);
  }

  /** Sets what is told when the user asks to open a day. */
  public void setOnDay(Consumer<LocalDate> action) {
    onDay = action;
  }

  /**
   * Sets what is told when the keyboard goes to a day of another year: the model of that year is
   * then expected in {@link #show}, which puts the user on the day.
   */
  public void setOnOtherYear(Consumer<LocalDate> action) {
    onOtherYear = action;
  }

  void open(LocalDate date) {
    onDay.accept(date);
  }

  Messages messages() {
    return messages;
  }

  private void describe() {
    setAccessibleText(
        model.get().isEmpty()
            ? messages.text("calendar.grid.name.empty")
            : messages.text("months.name", model.get().year()));
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new YearSkin(this);
  }
}
