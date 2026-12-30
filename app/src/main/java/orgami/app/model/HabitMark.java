package orgami.app.model;

import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.engine.agenda.HabitGraph;

/**
 * The graph of a habit in a row.
 *
 * @param description the same in words, for a screen reader
 */
public record HabitMark(HabitGraph graph, String description) {
  static HabitMark of(HabitGraph graph, Messages messages) {
    String state =
        graph.doneToday() ? "habit.done-today" : graph.due() ? "habit.due" : "habit.not-due";
    Optional<String> past =
        graph.daysPast() == 0
            ? Optional.empty()
            : Optional.of(
                messages.text(
                    "habit.past",
                    messages.count("habit.days", graph.daysDone()),
                    messages.whole(graph.daysPast())));
    return new HabitMark(
        graph,
        messages.text(
            "habit.text",
            Stream.concat(past.stream(), Stream.of(messages.text(state)))
                .collect(Collectors.joining(", "))));
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "HabitMark[days=" + graph.days().size() + "]";
  }
}
