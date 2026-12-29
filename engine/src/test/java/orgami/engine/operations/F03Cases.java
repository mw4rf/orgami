package orgami.engine.operations;

import java.util.List;
import java.util.Map;
import java.util.Random;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.operations.SetPriority.Choice;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.PriorityRange;

/** F03: {@link SetPriority}. */
final class F03Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F03";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-priority", (step, _, _) -> new SetPriority(argument(step)),
        "org-priority-up", (step, _, _) -> new SetPriority(new Choice.Step(true, step.again())),
        "org-priority-down", (step, _, _) -> new SetPriority(new Choice.Step(false, step.again())));
  }

  /** The carriage return would hide the keyword, and be the title (plan/SAFETY.md §2). */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return variant != Variant.MIXED_CARRIAGE_RETURNS
        || !one.name().equals("priority-add-empty-title");
  }

  @Override
  public List<Sample> samples() {
    return List.of((random, file, _) -> new SetPriority(anyChoice(random, file)));
  }

  private static Choice argument(Step step) {
    if (step.arguments().getFirst() instanceof Long value) {
      return new Choice.Value(Math.toIntExact(value));
    }
    if (step.text(0).equals("remove")) {
      return new Choice.None();
    }
    throw new IllegalArgumentException("argument of org-priority: " + step.text(0));
  }

  private static Choice anyChoice(Random random, OrgFile file) {
    PriorityRange range = file.settings().priorities();
    // A file can give them in the wrong order.
    int first = Math.min(range.highest(), range.lowest());
    int last = Math.max(range.highest(), range.lowest());
    return switch (random.nextInt(8)) {
      case 0 -> new Choice.None();
      case 1 -> new Choice.Value(random.nextInt(-2, 130));
      case 2, 3 -> new Choice.Step(random.nextBoolean(), random.nextBoolean());
      default -> new Choice.Value(random.nextInt(first, last + 1));
    };
  }
}
