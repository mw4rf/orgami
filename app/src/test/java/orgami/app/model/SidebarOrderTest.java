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
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.session.FilesOnDisk;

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
      Map<Path, Instant> times = new HashMap<>();
      for (int i = random.nextInt(30); i > 0; i--) {
        Path path = Path.of("d" + i, "f" + random.nextInt(9) + ".org");
        files.add(new Titled(path, "t" + random.nextInt(5)));
        if (random.nextInt(5) > 0) {
          times.put(path, Instant.ofEpochSecond(random.nextInt(4)));
        }
      }
      files.sort(BY_TITLE);
      FilesOnDisk disk =
          new FilesOnDisk(Set.of(), order.time().map(time -> Map.of(time, times)).orElse(Map.of()));
      List<Titled> ordered = order.files(files, Titled::path, disk);
      assertEquals(files.size(), ordered.size());
      assertEquals(new HashSet<>(files), new HashSet<>(ordered));

      Comparator<Titled> byTime =
          Comparator.comparing(file -> times.getOrDefault(file.path(), Instant.MIN));
      Comparator<Titled> byName =
          Comparator.comparing(file -> file.path().getFileName().toString());
      Comparator<Titled> expected =
          switch (order) {
            case TITLE -> BY_TITLE;
            case TITLE_DESCENDING -> BY_TITLE.reversed();
            case NAME -> byName.thenComparing(BY_TITLE);
            case NAME_DESCENDING -> byName.reversed().thenComparing(BY_TITLE);
            case CHANGED, MADE -> byTime.thenComparing(BY_TITLE);
            case CHANGED_DESCENDING, MADE_DESCENDING -> byTime.reversed().thenComparing(BY_TITLE);
          };
      Collections.shuffle(files, random);
      files.sort(expected);
      assertEquals(files, ordered, () -> order + " " + random);
    }
  }
}
