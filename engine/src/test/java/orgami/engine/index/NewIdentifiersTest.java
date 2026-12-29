package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;

class NewIdentifiersTest {
  private static final String FIRST = "aaaaaaaa-aaaa-4aaa-8aaa-00000000000";

  @Test
  void eachIsNewWhateverTheLetterCase() {
    String used =
        "* a\n:PROPERTIES:\n:ID: " + FIRST.toUpperCase(java.util.Locale.ROOT) + "1\n:END:\n";
    WorkspaceIndex index = WorkspaceIndex.of(List.of(FileIndex.of(Files.file("a.org", "", used))));
    AtomicInteger calls = new AtomicInteger();
    // Each one comes twice.
    Supplier<UUID> source = () -> UUID.fromString(FIRST + (1 + calls.getAndIncrement() / 2));

    NewIdentifiers lower = new NewIdentifiers(source, Files.preferences("").ids(), index);
    assertEquals(FIRST + "2", lower.get());
    assertEquals(FIRST + "3", lower.get());

    NewIdentifiers upper =
        new NewIdentifiers(source, Files.preferences("ids.case = \"upper\"").ids(), index);
    calls.set(0);
    assertEquals("AAAAAAAA-AAAA-4AAA-8AAA-000000000002", upper.get());
  }

  @Test
  void aSourceThatRepeatsItselfIsADefect() {
    NewIdentifiers ids =
        new NewIdentifiers(
            () -> UUID.fromString(FIRST + "1"), Files.preferences("").ids(), WorkspaceIndex.EMPTY);
    ids.get();
    assertThrows(IllegalStateException.class, ids::get);
  }
}
