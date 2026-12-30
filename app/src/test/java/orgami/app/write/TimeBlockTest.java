package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.write.DateChanges.Remark;
import orgami.app.write.DateChanges.Same;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.ClockTime;

/** The times that an entry gets where it is dropped. */
class TimeBlockTest {
  private static final LocalDate DAY = LocalDate.of(2024, 3, 1);

  private static SelectedEntry entry(String planning) {
    String text = "* TODO A\n" + (planning == null ? "" : planning + "\n");
    return new SelectedEntry(
        FileOutline.of(
                new SettingsReader(Preferences.DEFAULTS)
                    .read(Path.of("/a.org").toAbsolutePath(), SourceText.of(text)))
            .entries()
            .getFirst());
  }

  private static TimeBlock at(String time) {
    return new TimeBlock(
        DAY,
        Optional.ofNullable(time)
            .map(text -> text.split(":"))
            .map(part -> new ClockTime(Integer.parseInt(part[0]), Integer.parseInt(part[1]))));
  }

  @ParameterizedTest(name = "{0} at {1}")
  @CsvSource(
      delimiter = '|',
      value = {
        // The length is that of the preferences unless the entry has one.
        "  | 10:00 | 10:00-10:45",
        " SCHEDULED: <2024-02-28 Wed> | 10:00 | 10:00-10:45",
        " SCHEDULED: <2024-02-28 Wed 09:00> | 10:00 | 10:00-10:45",
        " SCHEDULED: <2024-02-28 Wed 09:00-11:20> | 10:00 | 10:00-12:20",
        " DEADLINE: <2024-02-28 Wed 09:00-11:20> | 10:00 | 10:00-10:45",
        // It ends with the day; one that has its length may go on after midnight, up to 29:59.
        "  | 23:30 | 23:30-24:00",
        " SCHEDULED: <2024-02-28 Wed 09:00-11:00> | 23:30 | 23:30-25:30",
        " SCHEDULED: <2024-02-28 Wed 08:00-18:00> | 23:30 | 19:55-29:55",
        // An end before the start is no length.
        " SCHEDULED: <2024-02-28 Wed 11:00-09:00> | 10:00 | 10:00-10:45",
        // On the day alone, the times stay.
        "  | | ",
        " SCHEDULED: <2024-02-28 Wed 09:00> | | 09:00",
        " SCHEDULED: <2024-02-28 Wed 09:00-11:20> | | 09:00-11:20",
      })
  void times(String planning, String start, String expected) {
    assertEquals(
        Optional.ofNullable(expected),
        at(start)
            .times(entry(planning), 45)
            .map(
                times -> text(times.start()) + times.end().map(end -> "-" + text(end)).orElse("")));
  }

  private static String text(ClockTime time) {
    return "%02d:%02d".formatted(time.toMinutes() / 60, time.toMinutes() % 60);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        " | ",
        "SCHEDULED: <2024-02-28 Wed 09:00-11:20 +1w -2d> | ",
        "SCHEDULED: <1970-01-01 Thu> | ",
        "SCHEDULED: <2024-02-28 Wed>--<2024-03-02 Sat> | RANGE_LOST",
        "SCHEDULED: <1970-01-01 Thu>--<1970-01-03 Sat> | RANGE_LOST",
      })
  void whatAnyOtherDateWouldCost(String planning, Remark expected) {
    assertEquals(Optional.ofNullable(expected), TimeBlock.loss(entry(planning)));
  }

  @Test
  void whereItIsAlreadyNothingIsWritten() {
    SelectedEntry entry = entry("SCHEDULED: <2024-03-01 Fri 10:00-11:00 +1w>");
    assertInstanceOf(Same.class, at("10:00").schedule(entry, 30));
    assertInstanceOf(Same.class, at(null).schedule(entry, 30));
  }
}
