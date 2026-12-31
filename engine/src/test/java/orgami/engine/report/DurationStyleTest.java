package orgami.engine.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.FormatPreferences.DurationDisplay;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty.Type;

/** How long a duration is and how it is shown, compared with the column views of Emacs. */
class DurationStyleTest {
  private static final Path CASES =
      Path.of(System.getProperty("orgami.oracle.directory")).resolve("cases");

  /** Each row of the table that Emacs wrote: the title, the effort and the clocked time. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "sum-durations | duration_display = 'h:mm'",
        "sum-durations-days | duration_display = 'd h:mm'",
        "sum-durations-decimal | duration_display = 'decimal'",
        "sum-durations-working-days | duration_display = 'd h:mm' ; hours_per_day = 8 ; days_per_week = 5",
      },
      quoteCharacter = '`')
  void sumsAreThoseOfEmacs(String name, String settings) throws IOException {
    String[] lines = settings.split(" ; ");
    String preferences =
        "[format]\n"
            + lines[0]
            + "\n[durations]\n"
            + String.join("\n", List.of(lines).subList(1, lines.length))
            + "\n";
    Map<String, List<String>> table = table(CASES.resolve(name + "/expected.org"));
    FileOutline file =
        FileOutline.of(
            orgami.engine.Files.file(
                "input.org", preferences, Files.readString(CASES.resolve(name + "/input.org"))));
    DurationStyle style = DurationStyle.of(orgami.engine.Files.preferences(preferences));

    // The entry that has the column view shows the sums of all; the others what is written.
    List<String> sums = table.get("Garden");
    assertEquals(sums.get(0), Total.of("Effort", Type.DURATION, file.entries()).format(style));
    assertEquals(sums.get(1), style.format(BigDecimal.valueOf(60L * (50 * 60 + 5))));
  }

  private static Map<String, List<String>> table(Path file) throws IOException {
    Map<String, List<String>> rows = new HashMap<>();
    for (String line : Files.readAllLines(file)) {
      if (line.startsWith("| ") && !line.contains("ITEM")) {
        String[] cells = line.split("\\|", -1);
        rows.put(cells[1].strip(), List.of(cells[2].strip(), cells[3].strip()));
      }
    }
    return rows;
  }

  @Test
  void aStyleIsThatOfThePreferences() {
    assertEquals(new DurationStyle(DurationDisplay.HOURS, 24), DurationStyle.HOURS);
    Preferences wanted =
        orgami.engine.Files.preferences(
            "format.duration_display = 'd h:mm'\ndurations.hours_per_day = 8\n");
    assertEquals(new DurationStyle(DurationDisplay.DAYS, 8), DurationStyle.of(wanted));
  }
}
