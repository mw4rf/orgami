package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.oracle.EntriesDump;

/** Each entry means what it means to Emacs: every block of every dump of entries. */
class EntriesDumpTest {
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.EntriesDump#all")
  void entriesAreThoseOfEmacs(EntriesDump dump) {
    List<EntryInfo> entries = FileOutline.of(dump.file()).entries();

    List<String> actual = entries.stream().map(entry -> String.join("\n", lines(entry))).toList();
    assertEquals(
        dump.entries().stream()
            .map(block -> String.join("\n", block.stream().filter(EntriesDumpTest::known).toList()))
            .toList(),
        actual);
  }

  private static boolean known(String line) {
    return line.matches("(entry|keyword|state|priority):.*");
  }

  private static List<String> lines(EntryInfo entry) {
    List<String> lines = new ArrayList<>();
    lines.add("entry: " + (entry.line() + 1));
    entry.keyword().ifPresent(keyword -> lines.add(EntriesDump.line("keyword", keyword)));
    entry.state().ifPresent(state -> lines.add("state: " + state.name().toLowerCase(Locale.ROOT)));
    lines.add("priority: " + entry.prioritySortValue());
    return lines;
  }
}
