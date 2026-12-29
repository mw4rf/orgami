package orgami.engine.operations;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.operations.FeatureCases.Deviation;
import orgami.engine.operations.FeatureCases.FilesTranslation;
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
          new F02Cases(), //
          new F03Cases(), //
          new F04Cases(), //
          new F05Cases(), //
          new F06Cases(), //
          new F07Cases(), //
          new F08Cases(), //
          new F09Cases(), //
          new F10Cases(), //
          new F11Cases(), //
          new F12Cases(), //
          new F13Cases(), //
          new F14Cases(), //
          new F15Cases(), //
          new F16Cases(), //
          new F17Cases(), //
          new F18Cases(), //
          new F19Cases(), //
          new F20Cases(), //
          new F21Cases());

  /** The operations of plan/FIDELITY.md of which every case is replayed. */
  static final Set<String> IMPLEMENTED =
      FEATURES.stream().map(FeatureCases::feature).collect(Collectors.toUnmodifiableSet());

  static final Map<String, FilesTranslation> COMMANDS = commands(FEATURES);

  /** Returns the translations of some features, each command once. */
  static Map<String, FilesTranslation> commands(List<FeatureCases> features) {
    return union(
        Stream.concat(
            features.stream().map(FeatureCases::fileCommands),
            features.stream().map(feature -> onOneFile(feature.commands()))));
  }

  private static Map<String, FilesTranslation> onOneFile(Map<String, Translation> commands) {
    Map<String, FilesTranslation> all = new HashMap<>();
    commands.forEach((name, command) ->
        all.put(
            name,
            (step, files) ->
                List.of(
                    new FileChange(
                        step.file(),
                        files.entry(),
                        command.of(step, files.file(), files.entry())))));
    return all;
  }

  /** Returns what was registered for a feature that exists. */
  static FeatureCases feature(String name) {
    return FEATURES.stream().filter(one -> one.feature().equals(name)).findFirst().orElseThrow();
  }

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
