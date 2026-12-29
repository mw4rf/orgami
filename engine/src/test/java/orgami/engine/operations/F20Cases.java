package orgami.engine.operations;

import java.util.List;
import java.util.Map;

/** F20: {@link DeleteSubtree}. */
final class F20Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F20";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-cut-subtree",
        (step, _, _) -> new DeleteSubtree(((Long) step.prefix().orElse(1L)).intValue()));
  }

  /** With the only lines that end otherwise, the others would change meaning: it is refused. */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    boolean mixed = variant == Variant.MIXED || variant == Variant.MIXED_CARRIAGE_RETURNS;
    return !(mixed && leavesNothing(one));
  }

  /** What is inside the entry goes away with it. The expected text after nothing is not one. */
  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    return switch (neighbours) {
      case BEFORE -> true;
      case AFTER -> !leavesNothing(one);
      case INSIDE -> false;
    };
  }

  private static boolean leavesNothing(OperationCase one) {
    return one.expected(one.profiles().getFirst()).isEmpty();
  }

  @Override
  public List<Sample> samples() {
    return List.of((random, _, _) -> new DeleteSubtree(random.nextInt(4) == 0 ? 2 : 1));
  }
}
