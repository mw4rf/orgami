package orgami.engine.agenda;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.HabitsDump;
import orgami.engine.preferences.HabitPreferences;

/** A habit is what Org reads of it, and its graph has the colour of Org on every day. */
class HabitDumpTest {
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.HabitsDump#all")
  void habitsAreThoseOfEmacs(HabitsDump dump) {
    HabitPreferences preferences = dump.reading().preferences().agenda().habit();
    List<List<String>> found = new ArrayList<>();
    for (EntryInfo entry : FileOutline.of(dump.reading().file()).entries()) {
      Habit.of(entry).ifPresent(habit -> found.add(lines(entry, habit, dump.today(), preferences)));
    }

    assertEquals(text(dump.habits()), text(found));
  }

  /** So that a change of the reader cannot make the comparison empty. */
  @Test
  void theDumpsHaveHabits() {
    long habits = HabitsDump.all().stream().mapToLong(dump -> dump.habits().size()).sum();

    assertTrue(habits > 500, "habits: " + habits);
  }

  private static List<String> lines(
      EntryInfo entry, Habit.Reading reading, LocalDate today, HabitPreferences preferences) {
    List<String> lines = new ArrayList<>();
    lines.add("habit: " + (entry.line() + 1));
    if (!(reading instanceof Habit.Read(Habit habit))) {
      lines.add("refused");
      return lines;
    }
    lines.add("scheduled: " + LocalDate.ofEpochDay(habit.scheduled()));
    String type =
        switch (habit.type()) {
          case CUMULATE -> "+";
          case CATCH_UP -> "++";
          case RESTART -> ".+";
        };
    lines.add("repeater: " + type + " " + habit.interval());
    habit
        .limit()
        .ifPresent(
            limit -> lines.add("limit: " + limit + " " + LocalDate.ofEpochDay(habit.deadline())));
    lines.add(
        ("done: "
                + Arrays.stream(habit.doneDays(preferences))
                    .mapToObj(day -> LocalDate.ofEpochDay(day).toString())
                    .collect(Collectors.joining(" ")))
            .strip());
    lines.add("urgency: " + habit.urgency(today));
    HabitGraph graph = habit.graph(today, preferences);
    // Emacs has one more character, without a colour.
    lines.add(
        "faces: "
            + graph.days().stream().map(HabitDumpTest::face).collect(Collectors.joining())
            + "-");
    lines.add(
        "marks: "
            + graph.days().stream()
                .map(day -> day.done() ? "*" : day.date().equals(today) ? "!" : ".")
                .collect(Collectors.joining())
            + ".");
    assertEquals(
        Optional.of(today.minusDays(preferences.precedingDays())),
        graph.days().stream().findFirst().map(HabitGraph.Day::date));
    return lines;
  }

  private static String face(HabitGraph.Day day) {
    String letter = day.stage().name().substring(0, 1);
    return day.pale() ? letter.toLowerCase(java.util.Locale.ROOT) : letter;
  }

  private static String text(List<List<String>> habits) {
    return habits.stream()
        .map(lines -> String.join("\n", lines))
        .collect(Collectors.joining("\n\n"));
  }
}
