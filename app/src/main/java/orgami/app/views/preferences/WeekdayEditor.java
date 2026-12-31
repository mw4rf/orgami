package orgami.app.views.preferences;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.layout.FlowPane;
import orgami.app.i18n.Messages;

/**
 * A day of the week in a month: its rank, the day and the month, as the table of the file. It is a
 * value once all three are chosen.
 */
final class WeekdayEditor extends FieldEditor {
  private static final List<Long> RANKS = List.of(1L, 2L, 3L, 4L, 5L, -1L, -2L, -3L, -4L, -5L);

  private final ChoiceEditor rank;
  private final ChoiceEditor weekday;
  private final ChoiceEditor month;
  private final FlowPane box = new FlowPane();

  WeekdayEditor(Messages messages) {
    rank = choice("rank", RANKS, messages);
    weekday =
        choice(
            "week-start",
            Stream.of(DayOfWeek.values()).map(day -> day.name().toLowerCase(Locale.ROOT)).toList(),
            messages);
    month = choice("month", LongStream.rangeClosed(1, 12).boxed().toList(), messages);
    weekday.control().setAccessibleText(messages.text("preferences.field.holiday.float.weekday"));
    month.control().setAccessibleText(messages.text("preferences.field.holiday.float.month"));
    box.getStyleClass().add("preference-weekday");
    box.getChildren().setAll(rank.node(), weekday.node(), month.node());
  }

  private ChoiceEditor choice(String set, List<?> values, Messages messages) {
    ChoiceEditor choice =
        new ChoiceEditor(
            new Field.Choice(set, values, Optional.empty(), Optional.empty()), messages);
    choice.setOnCommit(_ -> choose());
    return choice;
  }

  private void choose() {
    if (Stream.of(rank, weekday, month).allMatch(part -> part.chosen().isPresent())) {
      commit(
          Map.of(
              "month",
              month.chosen().get(),
              "weekday",
              weekday.chosen().get(),
              "rank",
              rank.chosen().get()));
    }
  }

  ChoiceEditor rank() {
    return rank;
  }

  ChoiceEditor weekday() {
    return weekday;
  }

  ChoiceEditor month() {
    return month;
  }

  @Override
  Node node() {
    return box;
  }

  @Override
  Control control() {
    return rank.control();
  }

  @Override
  double leastWidth() {
    return Stream.of(rank, weekday, month).mapToDouble(ChoiceEditor::leastWidth).max().orElse(0);
  }

  @Override
  void setHelp(String text) {
    Stream.of(rank, weekday, month).forEach(part -> part.setHelp(text));
  }

  @Override
  void show(Object value) {
    if (value instanceof Map<?, ?> parts) {
      rank.show(part(parts, "rank"));
      weekday.show(part(parts, "weekday"));
      month.show(part(parts, "month"));
    }
  }

  /** An empty text is no value of any of them. */
  private static Object part(Map<?, ?> parts, String key) {
    Object part = parts.get(key);
    return part == null ? "" : part;
  }
}
