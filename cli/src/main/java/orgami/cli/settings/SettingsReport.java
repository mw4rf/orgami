package orgami.cli.settings;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferenceProblem.Severity;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.settings.file.ImportOutcome.Step;
import orgami.engine.settings.file.ImportOutcome.Written;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.ImportPlan.Effect;
import orgami.engine.settings.file.ImportPlan.Place;
import orgami.engine.settings.file.ImportPlan.Write;
import orgami.engine.settings.file.SettingsChange;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFile.Platform;
import orgami.engine.settings.file.SettingsPart;

/**
 * Describes settings in numbers. What it prints is a number, a name that orgami gives, or the
 * version that wrote a file if it looks like one: never a value, a path, the name of a palette or a
 * text (plan/M17.md).
 */
final class SettingsReport {
  /** The version is a text of the file, which may say anything. */
  private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z.+-]{1,40}");

  private static final String UNKNOWN = "unknown";

  private static final PreferencePath ROOTS = PreferencePath.of("workspace", "roots");

  private final PrintStream out;

  SettingsReport(PrintStream out) {
    this.out = out;
  }

  static String words(Set<SettingsPart> parts) {
    return parts.stream().map(SettingsPart::word).collect(Collectors.joining(", "));
  }

  // --- A file ----------------------------------------------------------------------

  void head(Head head) {
    // The only format there is: a reader refuses any other.
    out.println("format: " + SettingsFile.FORMAT);
    out.println("orgami: " + head.orgami().filter(VERSION.asMatchPredicate()).orElse(UNKNOWN));
    out.println("system: " + head.system().map(Platform::word).orElse(UNKNOWN));
  }

  void parts(SettingsFile file) {
    out.println(
        "preferences: "
            + file.preferences()
                .map(text -> "bytes " + size(text) + ", lines " + text.lines().count())
                .orElse("none"));
    out.println(
        "palettes: "
            + file.palettes().size()
            + ", bytes "
            + file.palettes().stream().mapToLong(one -> size(one.text())).sum());
    out.println(
        "stylesheet: " + file.stylesheet().map(one -> "bytes " + size(one.text())).orElse("none"));
    out.println(
        "pinned files: " + file.pinned().map(all -> String.valueOf(all.size())).orElse("none"));
    out.println("arrangement: keys " + file.arrangement().size());
  }

  void unknown(int count) {
    out.println("unknown keys, left out: " + count);
  }

  void problems(SettingsFile file) {
    file.preferences()
        .ifPresent(text -> {
          List<PreferenceProblem> problems =
              PreferencesDocument.of(text.getBytes(StandardCharsets.UTF_8)).result().problems();
          out.println(
              "problems of the preferences: "
                  + Arrays.stream(Severity.values())
                      .map(severity ->
                          word(severity)
                              + "s "
                              + problems.stream()
                                  .filter(problem -> problem.severity() == severity)
                                  .count())
                      .collect(Collectors.joining(", ")));
        });
  }

  /** Says where problems are and not what they are, since the words may quote the preferences. */
  static void places(List<PreferenceProblem> problems, PrintStream err) {
    for (PreferenceProblem problem : problems) {
      err.println(
          "settings: "
              + word(problem.severity())
              + " at line "
              + problem.line()
              + ", column "
              + problem.column()
              + " of the preferences");
    }
  }

  // --- An import -------------------------------------------------------------------

  void plan(ImportPlan plan) {
    out.println("parts to import: " + words(plan.chosen()));
    if (plan.preferences().isPresent()) {
      out.println(
          "settings: "
              + Arrays.stream(SettingsChange.Kind.values())
                  .map(kind ->
                      word(kind)
                          + " "
                          + plan.changes().stream().filter(one -> one.kind() == kind).count())
                  .collect(Collectors.joining(", ")));
    }
    if (!plan.palettes().isEmpty()) {
      out.println(
          "palettes: "
              + Arrays.stream(Effect.values())
                  .map(effect ->
                      effect(effect)
                          + " "
                          + plan.palettes().stream().filter(one -> one.effect() == effect).count())
                  .collect(Collectors.joining(", ")));
    }
    stylesheet(plan).ifPresent(words -> out.println("stylesheet: " + words));
    out.println(
        "paths: "
            + plan.places().size()
            + ", not here "
            + plan.places().stream().filter(place -> !place.here()).count());
    roots(plan);
    for (Write write : plan.writes()) {
      out.println("to write: " + step(write.step(), write.count(), write.bytes()));
    }
    if (!plan.atNextStart().isEmpty()) {
      out.println(
          "at the next start of orgami: "
              + plan.atNextStart().stream()
                  .map(later ->
                      switch (later) {
                        case PINNED -> "pinned files";
                        case ARRANGEMENT -> "arrangement";
                        case LANGUAGE -> "language";
                        case SHORTCUTS -> "shortcuts";
                      })
                  .collect(Collectors.joining(", ")));
    }
  }

  void written(Written written) {
    out.println("written: " + step(written.step(), written.count(), OptionalLong.empty()));
  }

  private static Optional<String> stylesheet(ImportPlan plan) {
    return switch (plan.sheetFate()) {
      case NONE -> Optional.empty();
      case WRITTEN -> Optional.of(effect(plan.sheetEffect()));
      case WRITTEN_BESIDE ->
          Optional.of(effect(plan.sheetEffect()) + ", put beside the preferences and named there");
      case HERE ->
          Optional.of("not written, as a file is where the preferences of the file look for it");
      case NOT_WITHOUT_PREFERENCES ->
          Optional.of("not written, as its place is in the preferences, which are not imported");
    };
  }

  /** A folder is known by its number in {@code workspace.roots}, where the user finds it. */
  private void roots(ImportPlan plan) {
    List<Place> roots =
        plan.places().stream().filter(place -> place.key().equals(Optional.of(ROOTS))).toList();
    boolean missing = false;
    for (int i = 0; i < roots.size(); i++) {
      Place root = roots.get(i);
      if (!root.here()) {
        missing = true;
        out.println(
            "root "
                + (i + 1)
                + ": not here"
                + (plan.mustChoose().contains(root.written())
                    ? ", and the path of another system: it must be given a place"
                    : ""));
      }
    }
    if (missing) {
      out.println(
          "(root N is the Nth folder of workspace.roots in the file; --root 'OLD=NEW' gives it a"
              + " place here, with OLD as the file writes it)");
    }
  }

  private static String step(Step step, int count, OptionalLong bytes) {
    String counted =
        switch (step) {
          case PALETTES -> "palettes " + count;
          case PINNED -> "pinned files " + count;
          case ARRANGEMENT -> "keys " + count;
          case FORMER -> "the settings in force";
          case STYLESHEET, PREFERENCES -> "";
        };
    String size = bytes.isPresent() ? "bytes " + bytes.getAsLong() : "";
    String both = counted + (counted.isEmpty() || size.isEmpty() ? "" : ", ") + size;
    return step.place() + (both.isEmpty() ? "" : ": " + both);
  }

  private static String effect(Effect effect) {
    return switch (effect) {
      case NEW -> "new";
      case SAME -> "the same as here";
      case REPLACES -> "in place of one that is here";
    };
  }

  private static String word(Enum<?> constant) {
    return constant.name().toLowerCase(Locale.ROOT);
  }

  private static long size(String text) {
    return text.getBytes(StandardCharsets.UTF_8).length;
  }
}
