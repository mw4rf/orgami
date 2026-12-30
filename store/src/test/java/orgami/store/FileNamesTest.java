package orgami.store;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileNamesTest {
  @ParameterizedTest
  @ValueSource(
      strings = {
        "con.org",
        "CON",
        "Prn.org",
        "aux.org",
        "nul.tar.org",
        "nul .org",
        "com1.org",
        "COM0.csv",
        "lpt9.ics",
        "com\u00b2.org",
        "conin$",
        "conout$.org",
        "a.org.",
        "a.org ",
        "a:b.org",
        "a*b.org",
        "a?.org",
        "a\"b.org",
        "a<b.org",
        "a|b.org",
        "a\\b.org",
        "a\tb.org",
        ""
      })
  void windowsHasNoSuchName(String name) {
    assertFalse(FileNames.fitWindows(name));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a.org", "console.org", "context.org", "com.org", "com10.org", "lpt.org", "nullable.org",
        ".org", " a.org", "a b.org", "\u00e9t\u00e9.org", "2026-01-02.org", "a.con.org", "conin.org"
      })
  void windowsHasSuchANameLikeAnyOther(String name) {
    assertTrue(FileNames.fitWindows(name));
  }

  /** The path of a new file, which other programs must open too. */
  @Test
  void aPathHasALimitOnWindowsOnly() {
    MemoryFileOps ops = new MemoryFileOps(() -> Instant.EPOCH);
    FileOps windows = new WindowsLikeFileOps(ops);
    Path longest = Path.of("x".repeat(259));
    Path longer = Path.of("x".repeat(260));

    assertTrue(FileNames.reachable(windows, longest));
    assertFalse(FileNames.reachable(windows, longer));
    assertTrue(FileNames.reachable(ops, longer));
  }

  @Test
  void theNamesOfWindowsAreRefusedThereOnly() {
    MemoryFileOps ops = new MemoryFileOps(() -> Instant.EPOCH);
    assertTrue(FileNames.fit(ops, Path.of("con.org")));
    assertFalse(FileNames.fit(new WindowsLikeFileOps(ops), Path.of("con.org")));
  }
}
