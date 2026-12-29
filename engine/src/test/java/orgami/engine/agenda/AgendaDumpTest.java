package orgami.engine.agenda;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.AgendaDump;
import orgami.orgcore.text.SourceText;

/**
 * The agenda is the one of Emacs: every line of every dump, in the same order. Lines with a
 * repeater are left out on both sides.
 */
class AgendaDumpTest {
  private static final Pattern PLACE = Pattern.compile("item: (\\S+) entry=(\\d+) line=(\\d+).*");
  private static final Pattern REPEATER = Pattern.compile("\\+[0-9]+[hdwmy]");

  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void daysAreThoseOfEmacs(AgendaDump dump) {
    assertEquals(
        String.join("\n", withoutRepeaters(dump, dump.days())),
        String.join("\n", withoutRepeaters(dump, lines(agenda(dump)))));
  }

  /**
   * Emacs evaluates the expressions of the diary. orgami reports them, whatever the day, so each
   * one that Emacs lists must be among them, and there is none that Emacs never lists.
   */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void diaryExpressionsAreReported(AgendaDump dump) {
    Set<String> listed = new TreeSet<>();
    for (String line : dump.days()) {
      if (diary(line)) {
        Matcher place = PLACE.matcher(line);
        assertTrue(place.matches());
        listed.add(place.group(1) + " " + place.group(2) + " " + place.group(3));
      }
    }

    Set<String> reported =
        agenda(dump).unevaluated().stream()
            .map(date -> {
              String kind =
                  date.place() == UnevaluatedDate.Place.LINE
                      ? "sexp"
                      : date.place().name().toLowerCase(Locale.ROOT);
              return kind
                  + " "
                  + (date.entry().line() + 1)
                  + " "
                  + lineOf(date.entry(), date.span().start());
            })
            .collect(Collectors.toCollection(TreeSet::new));
    assertEquals(listed, reported);
  }

  /** So that a change of the reader cannot make the comparison empty. */
  @Test
  void theDumpsHaveItems() {
    long items =
        AgendaDump.all().stream()
            .flatMap(dump -> dump.days().stream())
            .filter(line -> line.startsWith("item:"))
            .count();

    assertTrue(items > 700, "items: " + items);
  }

  static Agenda agenda(AgendaDump dump) {
    return Agenda.of(
        List.of(AgendaFile.of(FileOutline.of(dump.file()))),
        new AgendaPeriod(dump.first(), dump.length()),
        dump.today(),
        dump.preferences().agenda(),
        dump.logMode().stream()
            .map(kind -> LogRecordKind.valueOf(kind.toUpperCase(Locale.ROOT)))
            .collect(Collectors.toSet()));
  }

  private static List<String> withoutRepeaters(AgendaDump dump, List<String> lines) {
    SourceText source = dump.file().document().source();
    return withoutEmptyDays(
        lines.stream()
            .filter(line -> !diary(line))
            .filter(line -> {
              Matcher place = PLACE.matcher(line);
              return !place.matches()
                  || !REPEATER
                      .matcher(source.text(source.lineSpan(Integer.parseInt(place.group(3)) - 1)))
                      .find();
            }));
  }

  private static boolean diary(String line) {
    return line.endsWith(" diary=yes") || line.startsWith("item: sexp ");
  }

  private static List<String> withoutEmptyDays(java.util.stream.Stream<String> lines) {
    List<String> kept = new ArrayList<>();
    for (String line : lines.toList()) {
      if (line.startsWith("day:") && !kept.isEmpty() && kept.getLast().startsWith("day:")) {
        kept.removeLast();
      }
      kept.add(line);
    }
    if (!kept.isEmpty() && kept.getLast().startsWith("day:")) {
      kept.removeLast();
    }
    return kept;
  }

  /** Writes the lines of a dump. */
  static List<String> lines(Agenda agenda) {
    List<String> lines = new ArrayList<>();
    for (AgendaDay day : agenda.days()) {
      if (!day.occurrences().isEmpty()) {
        lines.add("day: " + day.date());
        day.occurrences().forEach(occurrence -> lines.add(line(occurrence)));
      }
    }
    return lines;
  }

  private static String line(Occurrence occurrence) {
    EntryInfo entry = occurrence.entry();
    StringBuilder line = new StringBuilder("item: ");
    line.append(occurrence.kind().name().toLowerCase(Locale.ROOT).replace('_', '-'));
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
    return line.toString();
  }

  private static int lineOf(EntryInfo entry, int offset) {
    SourceText source = entry.file().document().source();
    return source.positionAt(offset).line() + 1;
  }
}
