package orgami.engine.agenda;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.AgendaDump;
import orgami.orgcore.text.SourceText;

/** The agenda is the one of Emacs: every line of every dump, in the same order. */
class AgendaDumpTest {
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void daysAreThoseOfEmacs(AgendaDump dump) {
    assertEquals(String.join("\n", dump.comparable()), String.join("\n", lines(agenda(dump))));
  }

  /**
   * Of the expressions that orgami does not read it says so, whatever the day: those that Emacs
   * evaluates as Lisp, and those that Emacs refuses.
   */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void otherDiaryExpressionsAreReported(AgendaDump dump) {
    List<Integer> reported =
        agenda(dump).unevaluated().stream()
            .map(date -> lineOf(date.entry(), date.span().start()))
            .toList();

    if (dump.hasOtherExpressions()) {
      List<String> lines = dump.file().document().source().text().lines().toList();
      assertEquals(
          IntStream.rangeClosed(1, lines.size())
              .filter(line -> lines.get(line - 1).contains("%%("))
              .boxed()
              .toList(),
          reported.stream().sorted().toList());
    } else if (!dump.reading().source().equals("diary-forms.org")) {
      assertEquals(List.of(), reported);
    }
  }

  /** So that a change of the reader cannot make the comparison empty. */
  @Test
  void theDumpsHaveItems() {
    long items =
        AgendaDump.all().stream()
            .flatMap(dump -> dump.days().stream())
            .filter(line -> line.startsWith("item:"))
            .count();

    assertTrue(items > 1200, "items: " + items);
  }

  static Agenda agenda(AgendaDump dump) {
    return Agenda.of(
        List.of(AgendaFile.of(FileOutline.of(dump.file()), dump.agendaPreferences())),
        new AgendaPeriod(dump.first(), dump.length()),
        dump.today(),
        dump.agendaPreferences());
  }

  /** Writes the lines of a dump. */
  static List<String> lines(Agenda agenda) {
    List<String> lines = new ArrayList<>();
    for (AgendaDay day : agenda.days()) {
      if (!day.occurrences().isEmpty()) {
        lines.add("day: " + day.date());
        day.occurrences()
            .forEach(occurrence -> {
              lines.add(line(occurrence));
              occurrence.text().map(AgendaDump::textLine).ifPresent(lines::add);
            });
      }
    }
    return lines;
  }

  private static String line(Occurrence occurrence) {
    EntryInfo entry = occurrence.entry();
    StringBuilder line = new StringBuilder("item: ");
    boolean inactive = occurrence.kind() == OccurrenceKind.INACTIVE;
    line.append(
        inactive
            ? occurrence.date().isPresent() ? "timestamp" : "range"
            : occurrence.kind().name().toLowerCase(Locale.ROOT).replace('_', '-'));
    line.append(" entry=").append(occurrence.line() + 1);
    line.append(" line=").append(lineOf(entry, occurrence.span().start()));
    occurrence.date().ifPresent(date -> line.append(" date=").append(date));
    if (occurrence.kind().isReminder()) {
      line.append(" days=").append(occurrence.distance());
    }
    occurrence.part().ifPresent(part -> line.append(" part=" + part.day() + "/" + part.days()));
    occurrence
        .time()
        .ifPresent(time ->
            line.append(
                String.format(
                    Locale.ROOT, " time=%02d:%02d", time.start().hour(), time.start().minute())));
    occurrence
        .time()
        .flatMap(TimeOfDay::minutes)
        .ifPresent(minutes -> line.append(" minutes=").append(minutes));
    boolean record =
        switch (occurrence.kind()) {
          case CLOSED, CLOCK, STATE -> true;
          default -> false;
        };
    if (!record) {
      entry
          .keyword()
          .ifPresent(keyword ->
              line.append(" keyword=" + keyword + " state=")
                  .append(entry.state().orElseThrow().name().toLowerCase(Locale.ROOT)));
    }
    String text = entry.file().document().source().text();
    if (text.startsWith("%%(", occurrence.span().start())
        || text.startsWith("<%%(", occurrence.span().start())) {
      line.append(" diary=yes");
    }
    if (occurrence.habit().isPresent()) {
      line.append(" habit=yes");
    }
    if (inactive) {
      line.append(" inactive=yes");
    }
    return line.toString();
  }

  private static int lineOf(EntryInfo entry, int offset) {
    SourceText source = entry.file().document().source();
    return source.positionAt(offset).line() + 1;
  }
}
