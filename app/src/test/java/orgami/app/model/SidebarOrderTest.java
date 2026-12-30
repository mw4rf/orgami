package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class SidebarOrderTest {
  private record Titled(Path path, String title) {}

  private static final Comparator<Titled> BY_TITLE =
      Comparator.comparing(Titled::title).thenComparing(Titled::path);

  /** Whatever order the files come in, there is one result, with each of them once. */
  @ParameterizedTest
  @EnumSource
  void eachOrderIsTotalAndTheSameEachTime(SidebarOrder order) {
    for (int seed = 0; seed < 200; seed++) {
      Random random = new Random(seed);
      List<Titled> files = new ArrayList<>();
      Map<Path, Instant> changed = new HashMap<>();
      for (int i = random.nextInt(30); i > 0; i--) {
        Path path = Path.of("f" + i);
        files.add(new Titled(path, "t" + random.nextInt(5)));
        if (random.nextInt(5) > 0) {
          changed.put(path, Instant.ofEpochSecond(random.nextInt(4)));
        }
      }
      files.sort(BY_TITLE);
      List<Titled> ordered = order.files(files, Titled::path, changed);
      assertEquals(files.size(), ordered.size());
      assertEquals(new HashSet<>(files), new HashSet<>(ordered));

      Comparator<Titled> byTime =
          Comparator.comparing(file -> changed.getOrDefault(file.path(), Instant.MIN));
      Comparator<Titled> expected =
          switch (order) {
            case TITLE -> BY_TITLE;
            case TITLE_DESCENDING -> BY_TITLE.reversed();
            case CHANGED -> byTime.thenComparing(BY_TITLE);
            case CHANGED_DESCENDING -> byTime.reversed().thenComparing(BY_TITLE);
          };
      Collections.shuffle(files, random);
      files.sort(expected);
      assertEquals(files, ordered, () -> order + " " + random);
    }
  }
}
