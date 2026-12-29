package orgami.engine.operations;

import java.util.Random;
import org.junit.jupiter.api.Test;

class DbgTest {
  @Test
  void show() throws Exception {
    StringBuilder out = new StringBuilder();
    for (String s :
        java.nio.file.Files.readString(
                java.nio.file.Path.of(
                    "/private/tmp/claude-501/s/949493754930/scratchpad/m4t08-capture/seeds"))
            .trim()
            .split("\\s+")) {
      Random r = new Random(Integer.parseInt(s));
      int p = r.nextInt(5);
      String t = GeneratedFilesTest.text(r);
      int n =
          Harness.file(orgami.engine.preferences.Preferences.DEFAULTS, t)
              .document()
              .allEntries()
              .size();
      out.append(
          "seed "
              + s
              + " prefs "
              + p
              + " entry "
              + (n > 0 ? r.nextInt(n) : -1)
              + "\n"
              + t
              + "<EOF>\n");
    }
    java.nio.file.Files.writeString(
        java.nio.file.Path.of(
            "/private/tmp/claude-501/s/949493754930/scratchpad/m4t08-capture/dbg.out"),
        out);
  }
}
