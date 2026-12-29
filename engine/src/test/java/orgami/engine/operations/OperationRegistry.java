package orgami.engine.operations;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.operations.FeatureCases.Deviation;
import orgami.engine.operations.FeatureCases.Sample;
import orgami.engine.operations.FeatureCases.Translation;

/** The operations that exist, and what the tests know of all of them together. */
final class OperationRegistry {
  private OperationRegistry() {}

  /**
   * One line for each operation, in the order of plan/FIDELITY.md. The empty comment keeps the
   * formatter from joining the lines.
   */
  static final List<FeatureCases> FEATURES =
      List.of(
          new F01Cases(), //
          new F17Cases());

  /** The operations of plan/FIDELITY.md of which every case is replayed. */
  static final Set<String> IMPLEMENTED =
      FEATURES.stream().map(FeatureCases::feature).collect(Collectors.toUnmodifiableSet());

  static final Map<String, Translation> COMMANDS =
      union(FEATURES.stream().map(FeatureCases::commands));

  static final List<Sample> SAMPLES =
      FEATURES.stream().flatMap(feature -> feature.samples().stream()).toList();

  static final Map<String, String> NOT_REPLAYED =
      union(FEATURES.stream().map(FeatureCases::notReplayed));

  static final List<String> WRITTEN_BEFORE_FAILURE =
      FEATURES.stream()
          .flatMap(feature -> feature.writtenBeforeFailure().stream())
          .sorted()
          .toList();

  static final Map<String, Deviation> DEVIATIONS =
      union(
          Stream.concat(
              FEATURES.stream().map(FeatureCases::deviations), Stream.of(PendingCases.DEVIATIONS)));

  private static <T> Map<String, T> union(Stream<Map<String, T>> parts) {
    Map<String, T> all = new HashMap<>();
    parts.forEach(part ->
        part.forEach((name, value) -> {
          if (all.put(name, value) != null) {
            throw new IllegalStateException("registered twice: " + name);
          }
        }));
    return Map.copyOf(all);
  }
}
