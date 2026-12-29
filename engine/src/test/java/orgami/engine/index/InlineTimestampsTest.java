package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import orgami.engine.settings.OrgFile;

class InlineTimestampsTest {
  private static final Pattern ITEM =
      Pattern.compile("item: timestamp entry=(\\d+) line=(\\d+) .*");

  /** The places of timestamps are those that the agenda of Emacs lists. */
  @Test
  void timestampsAreFoundWhereEmacsReadsThem() throws IOException {
    Path cases = Path.of(System.getProperty("orgami.agenda.directory"));
    OrgFile file =
        orgami.engine.Files.file(
            "timestamp-places.org", "", Files.readString(cases.resolve("timestamp-places.org")));

    List<Integer> found =
        FileOutline.of(file).entries().stream()
            .flatMap(entry -> InlineTimestamps.of(entry).stream())
            .map(stamp -> file.document().source().positionAt(stamp.span().start()).line() + 1)
            .toList();

    List<Integer> listed =
        Files.readAllLines(cases.resolve("timestamp-places.org.agenda")).stream()
            .map(ITEM::matcher)
            .filter(Matcher::matches)
            .map(item -> Integer.valueOf(item.group(2)))
            .toList();
    assertEquals(5, listed.size());
    assertEquals(listed, found);
  }
}
