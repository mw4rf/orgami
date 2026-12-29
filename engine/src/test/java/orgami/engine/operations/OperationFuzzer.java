package orgami.engine.operations;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Runs the samples of every registered feature on every entry of generated files, through the real
 * gate, and again on the result. What it prints never comes from a file.
 *
 * <p>A seed gives one file, and the arguments of a sample depend on the seed, the feature, the
 * sample and the entry only: a feature that is added changes nothing for the others.
 */
final class OperationFuzzer {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  private static final Pattern COOKIE = Pattern.compile("\\[\\d*(?:%|/\\d*)\\]");

  /** Enough to see that something is wrong, whatever the time left. */
  private static final int MAX_FINDINGS = 20;

  /**
   * @param property what does not hold; for an exception, its class and where it was thrown
   * @param entry the place of the target in {@code allEntries}; -1 for the file
   */
  record Finding(String feature, int sample, String property, long seed, int entry) {}

  /** What is being run now, for whoever watches that it ends. */
  record Current(String feature, int sample, long seed, int entry, long startNanos) {}

  private final List<FeatureCases> features;
  private final List<FileChecks.Named> checks;
  private final Optional<Path> directory;
  private final PrintStream out;
  private final Set<List<Object>> known = new HashSet<>();
  private final List<Finding> findings = new ArrayList<>();
  private final Map<String, Map<String, Long>> outcomes = new TreeMap<>();
  private long files;
  private long ambiguous;
  private volatile Current current;

  /**
   * @param directory where the files that break a property are written; empty for nowhere
   */
  OperationFuzzer(List<FeatureCases> features, Optional<Path> directory, PrintStream out) {
    this(features, List.of(), directory, out);
  }

  /**
   * @param checks what is looked for in each file as a whole, once per sample
   */
  OperationFuzzer(
      List<FeatureCases> features,
      List<FileChecks.Named> checks,
      Optional<Path> directory,
      PrintStream out) {
    this.features = features;
    this.checks = checks;
    this.directory = directory;
    this.out = out;
  }

  /** Runs one file, then more until the time is over. */
  void runFor(long firstSeed, long nanos) {
    long start = System.nanoTime();
    long seed = firstSeed;
    do {
      runFile(seed++);
    } while (System.nanoTime() - start < nanos && findings.size() < MAX_FINDINGS);
  }

  List<Finding> findings() {
    return findings;
  }

  Optional<Current> current() {
    return Optional.ofNullable(current);
  }

  /** Runs every sample on every entry of the file that a seed gives. */
  void runFile(long seed) {
    FuzzedFiles.Input input = FuzzedFiles.input(seed);
    OrgFile file = Harness.file(input.preferences(), input.text());
    files++;
    for (int entry = 0; entry < file.document().allEntries().size(); entry++) {
      if (Harness.isAmbiguous(file.document(), entry)) {
        ambiguous++;
        continue;
      }
      for (FeatureCases feature : features) {
        for (int sample = 0; sample < feature.samples().size(); sample++) {
          current = new Current(feature.feature(), sample, seed, entry, System.nanoTime());
          Random random = random(seed, feature.feature(), sample, entry);
          Optional<String> broken =
              brokenProperty(feature, sample, random, file, entry, input.preferences());
          found(feature.feature(), sample, broken, seed, entry, input);
        }
      }
    }
    for (FileChecks.Named check : checks) {
      for (int sample = 0; sample < check.samples().size(); sample++) {
        current = new Current(check.name(), sample, seed, -1, System.nanoTime());
        Random random = random(seed, check.name(), sample, -1);
        Optional<String> broken = brokenProperty(check, sample, random, file, input.preferences());
        found(check.name(), sample, broken, seed, -1, input);
      }
    }
  }

  private static Random random(long seed, String feature, int sample, int entry) {
    return new Random(List.of(seed, feature, sample, entry).hashCode() * 31L + seed);
  }

  private void found(
      String feature,
      int sample,
      Optional<String> broken,
      long seed,
      int entry,
      FuzzedFiles.Input input) {
    current = null;
    if (broken.isPresent() && known.add(List.of(feature, sample, broken.get()))) {
      report(new Finding(feature, sample, broken.get(), seed, entry), input.text());
    }
  }

  private Optional<String> brokenProperty(
      FileChecks.Named check, int sample, Random random, OrgFile file, Preferences preferences) {
    try {
      FileChecks.Verdict verdict = check.samples().get(sample).check(random, file, preferences);
      outcomes
          .computeIfAbsent(check.name(), _ -> new TreeMap<>())
          .merge(verdict.outcome(), 1L, Long::sum);
      return verdict.broken();
    } catch (RuntimeException | StackOverflowError | AssertionError e) {
      return Optional.of(e.getClass().getName() + where(e));
    }
  }

  /** Returns the property that a sample breaks, without anything of the file. */
  private Optional<String> brokenProperty(
      FeatureCases feature,
      int sample,
      Random random,
      OrgFile file,
      int entry,
      Preferences preferences) {
    Operation operation;
    try {
      operation = feature.samples().get(sample).of(random, file, entry);
    } catch (RuntimeException | AssertionError e) {
      return Optional.of("no sample: " + e.getClass().getName() + where(e));
    }
    Attempt first = attempt(operation, file, entry, preferences);
    first.result().ifPresent(result -> count(feature.feature(), result));
    if (first.broken().isPresent()
        || !(first.result().orElseThrow() instanceof Harness.Result.Written(var after, var _))) {
      return first.broken();
    }
    OrgFile changed = Harness.file(preferences, after.text());
    if (entry >= changed.document().allEntries().size()
        || Harness.isAmbiguous(changed.document(), entry)) {
      return Optional.empty();
    }
    return attempt(operation, changed, entry, preferences)
        .broken()
        .map(property -> "again: " + property);
  }

  /** One run of an operation: what became of it, unless it threw, and what is wrong with that. */
  private record Attempt(Optional<Harness.Result> result, Optional<String> broken) {}

  private static Attempt attempt(
      Operation operation, OrgFile file, int entry, Preferences preferences) {
    try {
      Harness.Result result = Harness.run(operation, file, entry, preferences, NOW);
      return new Attempt(Optional.of(result), brokenBy(result, operation, file, entry));
    } catch (RuntimeException | StackOverflowError | AssertionError e) {
      // The message may quote the file.
      return new Attempt(Optional.empty(), Optional.of(e.getClass().getName() + where(e)));
    }
  }

  private static Optional<String> brokenBy(
      Harness.Result result, Operation operation, OrgFile file, int entry) {
    Document document = file.document();
    return switch (result) {
      case Harness.Result.Written(SourceText after, EditPlan plan) ->
          !Harness.keepsTheRest(document.source(), after, plan)
              ? Optional.of("text outside the regions has changed")
              : plan.regions().stream()
                      .allMatch(
                          region -> isInReach(region, plan, operation.reach(), document, entry))
                  ? Optional.empty()
                  : Optional.of("a region beyond the reach of the operation");
      case Harness.Result.Unwritten(Outcome.Refused(Refusal _, int offset)) ->
          offset <= document.source().length()
              ? Optional.empty()
              : Optional.of("a refusal beyond the end of the file");
      case Harness.Result.Unwritten _ -> Optional.empty();
      case Harness.Result.Stopped(var failures) ->
          Optional.of(
              "the gate refuses "
                  + failures.stream().map(failure -> failure.reason()).distinct().toList());
    };
  }

  /**
   * Returns whether a region is where the operation says that it writes: the text of the target,
   * the headline or a cookie of an entry above it, the missing final newline, or the place of
   * entries that it adds, which can be anywhere.
   */
  private static boolean isInReach(
      Region region, EditPlan plan, Operation.Reach reach, Document document, int target) {
    if (reach == Operation.Reach.WHOLE_FILE
        || region.scope() == Scope.Place.END_OF_FILE
        || isPlaceOfAdded(region.span(), plan, document)) {
      return true;
    }
    List<Entry> entries = document.allEntries();
    Entry entry = entries.get(target);
    if (contains(reach == Operation.Reach.ENTRY ? entry.ownSpan() : entry.span(), region.span())) {
      return true;
    }
    return entries.stream()
        .filter(above -> above != entry && contains(above.span(), entry.span()))
        .anyMatch(above ->
            contains(above.headline().span(), region.span())
                || contains(above.ownSpan(), region.span())
                    && COOKIE.matcher(document.source().text(region.span())).matches());
  }

  private static boolean isPlaceOfAdded(Span place, EditPlan plan, Document document) {
    List<Entry> entries = document.allEntries();
    return place.isEmpty()
        && plan.expectedDelta().entries().stream()
            .anyMatch(change ->
                change instanceof EntryChange.Added(int position, EntryOutline _)
                    && place.start()
                        == (position < entries.size()
                            ? entries.get(position).span().start()
                            : document.source().length()));
  }

  private static boolean contains(Span outer, Span inner) {
    return outer.start() <= inner.start() && inner.end() <= outer.end();
  }

  private void count(String feature, Harness.Result result) {
    String outcome =
        switch (result) {
          case Harness.Result.Written _ -> "Planned";
          case Harness.Result.Unwritten(Outcome.Refused(Refusal reason, int _)) ->
              reason.toString();
          case Harness.Result.Unwritten(Outcome other) -> other.getClass().getSimpleName();
          case Harness.Result.Stopped _ -> "Stopped";
        };
    outcomes.computeIfAbsent(feature, _ -> new TreeMap<>()).merge(outcome, 1L, Long::sum);
  }

  /** Names the first method of ours; the depth of a stack overflow makes its place meaningless. */
  private static String where(Throwable e) {
    if (e instanceof StackOverflowError) {
      return "";
    }
    for (StackTraceElement element : e.getStackTrace()) {
      if (element.getClassName().startsWith("orgami.")) {
        return " at " + element.getClassName() + "." + element.getMethodName();
      }
    }
    return "";
  }

  /** Says what was found, and writes the file that shows it. */
  void report(Finding finding, String text) {
    findings.add(finding);
    out.println(
        "FINDING "
            + finding.feature()
            + ", sample "
            + finding.sample()
            + ": "
            + finding.property());
    out.println("  seed " + finding.seed() + ", entry " + finding.entry());
    directory.ifPresent(place -> {
      Path file = place.resolve("operations-" + finding.seed() + ".org");
      try {
        Files.createDirectories(place);
        Files.writeString(file, text);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      out.println("  file " + file);
    });
    out.println("  again: ./og fuzz --target operations --minutes 0 --seed " + finding.seed());
  }

  void printProgress() {
    out.printf(Locale.ROOT, "%,d files, %,d ambiguous targets%n", files, ambiguous);
    outcomes.forEach((feature, counts) -> out.println(feature + " " + counts));
  }
}
