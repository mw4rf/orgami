package orgami.engine.operations;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/** F10: {@link EnsureId} and {@link EnsureIds}. */
final class F10Cases implements FeatureCases {
  private static final String EVERYWHERE = "orgami-oracle-id-get-create-everywhere";
  private static final String[] IDS = {"x", "11111111-1111-4111-8111-000000000001", "", "a b"};

  @Override
  public String feature() {
    return "F10";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-id-get-create",
        (step, _, entry) -> {
          PropertyHolder holder = F09Cases.holder(entry);
          // Emacs asks for an identifier only if there is none.
          String id = step.ids().isEmpty() ? "unused" : step.ids().getFirst();
          // With a prefix argument the command replaces the one there is: F09 does that.
          return step.prefix().isPresent()
              ? new SetProperty(holder, "ID", id)
              : new EnsureId(holder, id);
        },
        EVERYWHERE,
        (step, _, _) -> new EnsureIds(step.ids()));
  }

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, _, _) -> new EnsureId(PropertyHolder.ENTRY, F08Cases.any(random, IDS)),
        (random, file, _) ->
            new EnsureIds(
                IntStream.range(random.nextInt(20) == 0 ? 1 : 0, EnsureIds.missing(file))
                    .mapToObj(i -> "id-" + i)
                    .toList()));
  }

  /** The command on the whole file is right to change the entry that is added. */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return !isEverywhere(one)
        || variant != Variant.MIXED && variant != Variant.MIXED_CARRIAGE_RETURNS;
  }

  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    return !isEverywhere(one);
  }

  private static boolean isEverywhere(OperationCase one) {
    return one.steps().getFirst().command().equals(EVERYWHERE);
  }

  /** Links may lead to the identifier that Emacs replaces there. */
  @Override
  public Map<String, Deviation> deviations() {
    Map<String, String> files =
        Map.of(OperationCase.INPUT, "* Walk\n:PROPERTIES:\n:ID: old\n:ID:\n:END:\n");
    return Map.of(
        "id-existing-then-empty",
        new Deviation(
            Map.of("org-defaults", files, "sample-preferences", files), Optional.empty(), true));
  }
}
