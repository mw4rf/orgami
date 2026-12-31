package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** Pairs of texts for the tests of other packages: a generated file, and what a change made it. */
public final class GeneratedChanges {
  /**
   * @param operation the name of the operation, or {@code edit} for any other change
   */
  public record Change(Preferences preferences, String operation, String before, String after) {}

  private static final java.time.LocalDateTime NOW = java.time.LocalDateTime.of(2024, 2, 29, 14, 5);

  private GeneratedChanges() {}

  /** Returns what the operations make of the file of a seed, and that file against another one. */
  public static List<Change> of(long seed) {
    FuzzedFiles.Input input = FuzzedFiles.input(seed);
    Preferences preferences = input.preferences();
    OrgFile file = Harness.file(preferences, input.text());
    Random random = new Random(seed);
    List<Change> changes = new ArrayList<>();
    changes.add(new Change(preferences, "edit", input.text(), FuzzedFiles.input(seed + 1).text()));
    changes.add(
        new Change(preferences, "edit", input.text(), FuzzedFiles.damaged(random, input.text())));
    int count = file.document().allEntries().size();
    for (FeatureCases.Sample sample :
        count == 0 ? List.<FeatureCases.Sample>of() : OperationRegistry.SAMPLES) {
      int entry = random.nextInt(count);
      if (Harness.isAmbiguous(file.document(), entry)) {
        continue;
      }
      Operation operation = sample.of(random, file, entry);
      if (Harness.run(operation, file, entry, preferences, NOW)
          instanceof Harness.Result.Written(var after, var _)) {
        changes.add(new Change(preferences, operation.name(), input.text(), after.text()));
      }
    }
    return changes;
  }
}
