package orgami.orgcore.timestamp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.Interval.Unit;

class OrgTimestampTest {
  /** The forms of plan/ORG-FORMAT.md §4, and usual ones that it does not list. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "<2026-12-02 Wed>",
        "<2026-12-02 Wed 13:00>",
        "<2026-12-02 Wed 13:00-18:00>",
        "<2026-12-16 Wed +1m>",
        "<2026-12-16 Wed ++2w>",
        "<2026-12-16 Wed .+3d>",
        "<2026-12-16 Wed +4h>",
        "<2026-12-16 Wed +5y>",
        "<2026-12-16 Wed -3d>",
        "<2026-12-16 Wed +1m -3d>",
        "<2026-12-01 Tue>--<2026-12-03 Thu>",
        "[2026-12-05 Sat 21:44]",
        "<%%(diary-float 12 5 2)>",
        "[2026-12-01 Tue 08:00]--[2026-12-01 Tue 09:30]",
        "<2026-12-16 Wed 09:00-10:00 .+2d/4d --1w>",
        "<2026-12-02>",
        "<2026-12-02 13:00>",
        "<2026-12-07 Lun>",
        "<2026-12-05 sam.>",
        "<2026-12-02 \u6C34>",
        "<2026-12-02 Wed 25:30>",
        "<1970-01-15 Thu>",
        "<0000-01-01 Sat>",
        "<2026-02-30 Mon>",
        "<2026-12-02 Wed word 7x>",
        "<%%(diary-float 12 5 2) 10:00-11:00>",
      })
  void usualSpellingsAreFormattedIdentically(String text) {
    OrgTimestamp value = OrgTimestamp.parse(text).orElseThrow();

    assertEquals(text, value.format());
    assertEquals(text, value.formatOver(text));
  }

  /** The value has the usual spelling; the file keeps its own as long as the value is the same. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "<2026-12-02 Wed 9:05>|<2026-12-02 Wed 09:05>",
        "<2026-12-02  Wed   13:00 >|<2026-12-02 Wed 13:00>",
        "<2026-12-02 >|<2026-12-02>",
        "<2026-12-02 Wed\t13:00>|<2026-12-02 Wed 13:00>",
        "<2026-12-02 Wed -2d +1w>|<2026-12-02 Wed +1w -2d>",
        "<2026-12-02 13:00 Wed>|<2026-12-02 Wed 13:00>",
        "<2026-12-02 Wed+1w>|<2026-12-02 Wed +1w>",
        "<2026-12-02 Wed.+1w>|<2026-12-02 Wed .+1w>",
        "<2026-12-02 Wed 13:00+1w>|<2026-12-02 Wed 13:00 +1w>",
        "<2026-12-02 Wed 13:00--18:00>|<2026-12-02 Wed 13:00 --18:00>",
        "<2026-12-02 Wed +01w>|<2026-12-02 Wed +1w>",
        "<2026-12-02 Wed]|<2026-12-02 Wed>",
        "[2026-12-02 Wed>|[2026-12-02 Wed]",
      })
  void otherSpellingsAreKeptWhenUnchanged(String text, String usual) {
    OrgTimestamp value = OrgTimestamp.parse(text).orElseThrow();
    OrgTimestamp other = OrgTimestamp.parse("[1999-01-01]").orElseThrow();

    assertEquals(usual, value.format());
    assertEquals(text, value.formatOver(text));
    assertEquals(value, OrgTimestamp.parse(usual).orElseThrow());
    assertEquals("[1999-01-01]", other.formatOver(text));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "<",
        "<2026-12-02",
        "<2026-12-02 Wed",
        "2026-12-02",
        "<2026-1-2 Wed>",
        "<26-12-02 Wed>",
        "<2026-12-02Wed>",
        "<2026-12-02+1w>",
        "<2026-12-02\tWed>",
        "<2026-12-02 W\ned>",
        "<2026-12-02 <2026-12-02 Wed>",
        "<\u0662\u0660\u0662\u0666-12-02>",
        "(2026-12-02)",
        "<2026-12-02 Wed> ",
        "<2026-12-02 Wed>-<2026-12-03 Thu>",
        "<%%()>",
        "<%%(a>",
        "<%%a)>",
        "<%%(a <b> c)>",
        "<%%(a <%%(b)>",
      })
  void otherTextsAreNotTimestamps(String text) {
    assertEquals(Optional.empty(), OrgTimestamp.parse(text));
  }

  @Test
  void partsOfADateStamp() {
    assertEquals(
        new DateStamp(
            true,
            new OrgDate(2026, 12, 16),
            Optional.of("Wed"),
            Optional.of(new ClockTime(9, 0)),
            Optional.of(new ClockTime(10, 30)),
            Optional.of(
                new Repeater(
                    Repeater.Kind.RESTART,
                    new Interval(2, Unit.DAY),
                    Optional.of(new Interval(4, Unit.DAY)))),
            Optional.of(new Delay(false, new Interval(1, Unit.WEEK))),
            ""),
        OrgTimestamp.parse("<2026-12-16 Wed 09:00-10:30 .+2d/4d -1w>").orElseThrow());
  }

  /** A second time or cookie, and numbers that do not fit, are ignored and kept. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "<2026-12-02 Wed 13:00 18:00>|18:00",
        "<2026-12-02 Wed +1w +2w>|+2w",
        "<2026-12-02 Wed foo  bar>|foo bar",
        "<2026-12-02 Wed 013:00>|013:00",
        "<2026-12-02 Wed +99999999999999999999d>|+99999999999999999999d",
        "<2026-12-02 Wed +1x>|+1x",
      })
  void restOfADateStamp(String text, String rest) {
    DateStamp stamp = (DateStamp) OrgTimestamp.parse(text).orElseThrow();

    assertEquals(rest, stamp.rest());
    assertEquals(Optional.of("Wed"), stamp.dayName());
  }

  @Test
  void rangesTakeTheKindOfTheirStart() {
    OrgTimestamp mixed = OrgTimestamp.parse("<2026-12-02 Wed>--[2026-12-03 Thu]").orElseThrow();

    assertTrue(mixed instanceof DateRange);
    assertTrue(mixed.active());
    assertFalse(OrgTimestamp.parse("[2026-12-02]--[2026-12-03]").orElseThrow().active());
  }

  @Test
  void findsATimestampInsideAText() {
    String text = "at <2026-12-02 Wed>--<2026-12-03 Thu>--<2026-12-04 Fri>";

    assertEquals(37, TimestampParser.parseAt(text, 3, text.length()).orElseThrow().end());
    // The limit cuts the second date, then the first.
    assertEquals(19, TimestampParser.parseAt(text, 3, 36).orElseThrow().end());
    assertEquals(Optional.empty(), TimestampParser.parseAt(text, 3, 18));
    assertEquals(Optional.empty(), TimestampParser.parseAt(text, 2, text.length()));
    assertEquals(Optional.empty(), TimestampParser.parseAt(text, text.length(), text.length()));
  }

  @Test
  void impossibleDatesHaveNoLocalDate() {
    assertEquals(Optional.of(LocalDate.of(1970, 1, 15)), new OrgDate(1970, 1, 15).toLocalDate());
    assertEquals(Optional.empty(), new OrgDate(2026, 2, 30).toLocalDate());
    assertEquals(new OrgDate(2026, 12, 2), OrgDate.of(LocalDate.of(2026, 12, 2)));
  }

  @Test
  void valuesThatCannotBeWrittenAreRefused() {
    assertThrows(IllegalArgumentException.class, () -> stamp("W>d", ""));
    assertThrows(IllegalArgumentException.class, () -> stamp("two words", ""));
    assertThrows(IllegalArgumentException.class, () -> stamp("", ""));
    assertThrows(IllegalArgumentException.class, () -> stamp("Wed", "a] b"));
    assertThrows(IllegalArgumentException.class, () -> stamp("Wed", "a\nb"));
    assertThrows(IllegalArgumentException.class, () -> new DiarySexp("(a) > b"));
    assertThrows(IllegalArgumentException.class, () -> new DiarySexp("a"));
    assertThrows(IllegalArgumentException.class, () -> new OrgDate(10_000, 1, 1));
    assertThrows(IllegalArgumentException.class, () -> new Interval(-1, Unit.DAY));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new DateStamp(
                true,
                new OrgDate(2026, 12, 2),
                Optional.empty(),
                Optional.empty(),
                Optional.of(new ClockTime(9, 0)),
                Optional.empty(),
                Optional.empty(),
                ""));
  }

  private static DateStamp stamp(String dayName, String rest) {
    return new DateStamp(
        true,
        new OrgDate(2026, 12, 2),
        Optional.of(dayName),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        rest);
  }

  @Test
  void formattingGivesBackTheValueOfRandomTimestamps() {
    List<String> parts =
        List.of(
            " ", " ", "\t", "Wed", "x", ".", "+", "-", "/", ":", "[", "<", "%%(", "9", "13:00",
            "-18:00", "+1w", "++2d", ".+3h", "-3d", "--1m", "/4d", "\u00E9", "\r");
    int found = 0;
    for (int seed = 0; seed < 50_000; seed++) {
      Random random = new Random(seed);
      StringBuilder text = new StringBuilder("<2026-12-02 ");
      for (int i = random.nextInt(9); i > 0; i--) {
        text.append(parts.get(random.nextInt(parts.size())));
      }
      Optional<OrgTimestamp> value = OrgTimestamp.parse(text.append('>').toString());
      if (value.isPresent()) {
        found++;
        assertEquals(value, OrgTimestamp.parse(value.get().format()), "seed " + seed);
        assertEquals(text.toString(), value.get().formatOver(text.toString()), "seed " + seed);
      }
    }
    assertTrue(found > 30_000, "timestamps: " + found);
  }

  /** The figures come from plan/examples/DEMO-NOTES.md and from a count made with grep. */
  @Test
  void everyTimestampOfTheDemoFileIsFormattedIdentically() {
    SourceText source = Fixtures.source(Fixtures.DEMO);
    List<DateStamp> stamps = new ArrayList<>();
    int dateRanges = 0;
    int offset = 0;
    while (offset < source.length()) {
      Optional<TimestampParser.Found> found =
          TimestampParser.parseAt(source.text(), offset, source.length());
      if (found.isEmpty()) {
        offset++;
        continue;
      }
      OrgTimestamp value = found.get().timestamp();
      String written = source.text().substring(offset, found.get().end());
      assertTrue(written.equals(value.format()), "differs at " + source.positionAt(offset));
      switch (value) {
        case DateStamp stamp -> stamps.add(stamp);
        case DateRange(DateStamp start, DateStamp end) -> {
          dateRanges++;
          stamps.add(start);
          stamps.add(end);
        }
        case DiarySexp _ -> throw new AssertionError("at " + source.positionAt(offset));
      }
      offset = found.get().end();
    }

    assertEquals(1, dateRanges, "the clock line");
    assertEquals(141, count(stamps, DateStamp::active));
    assertEquals(190, count(stamps, stamp -> !stamp.active()));
    assertEquals(31, count(stamps, stamp -> stamp.end().isPresent()));
    assertEquals(4, count(stamps, s -> s.active() && s.start().isPresent() && s.end().isEmpty()));
    assertEquals(
        6, count(stamps, s -> List.of("Lun", "Mar", "Ven").contains(s.dayName().orElseThrow())));
    assertEquals(1, count(stamps, stamp -> stamp.date().equals(new OrgDate(1970, 1, 15))));
    assertEquals(0, count(stamps, stamp -> stamp.date().toLocalDate().isEmpty()));
    assertEquals(0, count(stamps, stamp -> !stamp.rest().isEmpty()));
  }

  private static long count(List<DateStamp> stamps, Predicate<DateStamp> condition) {
    return stamps.stream().filter(condition).count();
  }

  @Test
  void descriptionsHaveNoContent() {
    String text = "<2026-12-02 Wed 13:00>--<2026-12-03 Thu>";

    assertFalse(OrgTimestamp.parse(text).orElseThrow().toString().matches(".*[0-9].*"));
    assertFalse(OrgTimestamp.parse("<%%(private)>").orElseThrow().toString().contains("private"));
  }
}
