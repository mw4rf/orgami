package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class SystemVersionsTest {
  @Test
  void theyComeFromTheProperties() {
    Map<String, String> properties =
        Map.of(
            "jpackage.app-version", "1.2",
            "java.runtime.version", "25+36",
            "javafx.runtime.version", "27+1",
            "os.name", "Mac OS X",
            "os.version", "27.0",
            "os.arch", "aarch64");
    assertEquals(
        new SystemVersions("1.2", "25+36", "27+1", "Mac OS X 27.0 aarch64"),
        SystemVersions.of(properties::get));
  }

  @Test
  void whatIsNotKnownIsSaid() {
    assertEquals(
        new SystemVersions("not packaged", "unknown", "unknown", "unknown unknown unknown"),
        SystemVersions.of(_ -> null));
  }
}
