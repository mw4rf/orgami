package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** The names that go into the journal say what was done, and nothing of the text of the user. */
class OperationNamesTest {
  @Test
  void namesAreConstants() {
    OrgFile file = Harness.file(Preferences.DEFAULTS, "* TODO a\n* b\n");
    Map<Class<?>, String> names = new HashMap<>();
    for (FeatureCases.Sample sample : OperationRegistry.SAMPLES) {
      for (int seed = 0; seed < 50; seed++) {
        Operation operation = sample.of(new Random(seed), file, 0);
        String name = operation.name();
        assertTrue(name.matches("[a-z]+(-[a-z]+)+") && name.length() <= 64, name);
        assertEquals(name, names.computeIfAbsent(operation.getClass(), _ -> name));
      }
    }
    assertEquals(names.size(), names.values().stream().distinct().count(), names.toString());
    for (Class<?> kind : names.keySet()) {
      // Such a component would be the name of the operation without anybody having written it.
      assertTrue(
          Arrays.stream(kind.getRecordComponents())
              .map(RecordComponent::getName)
              .noneMatch("name"::equals),
          kind.getName());
    }
  }
}
