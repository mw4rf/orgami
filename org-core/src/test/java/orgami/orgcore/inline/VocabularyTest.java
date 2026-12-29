package orgami.orgcore.inline;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.orgcore.SyntaxDump;

/** The names that the parser knows are those that Emacs gives. */
class VocabularyTest {
  @Test
  void entities() {
    Set<String> names = new TreeSet<>(EntityNames.NAMES);
    IntStream.rangeClosed(1, EntityNames.MAX_SPACES)
        .forEach(count -> names.add("_" + " ".repeat(count)));
    assertEquals(new TreeSet<>(SyntaxDump.vocabulary("entity")), names);
  }

  /** The library for attachments is not loaded when Org starts. */
  @Test
  void linkTypes() {
    assertEquals(
        SyntaxDump.vocabulary("link-type").stream().collect(Collectors.toSet()),
        LinkParser.TYPES.stream()
            .filter(type -> !type.equals("attachment"))
            .collect(Collectors.toSet()));
  }
}
