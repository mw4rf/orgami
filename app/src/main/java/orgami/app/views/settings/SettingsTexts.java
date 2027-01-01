package orgami.app.views.settings;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.ClockWords;
import orgami.app.model.DateWords;
import orgami.app.session.SettingsOutcome;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.settings.file.ImportOutcome;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.ImportPlan.AtNextStart;
import orgami.engine.settings.file.ImportPlan.Effect;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsPart;
import orgami.store.ExportFile;

/** The words for the settings file: its export, the review of an import, and how each ended. */
public final class SettingsTexts {
  /** What is shown of the version of a file, which anyone may have written. */
  private static final Pattern VERSION = Pattern.compile("[0-9][0-9A-Za-z.+-]{0,39}");

  private static final String SEPARATOR = ", ";

  private final Messages messages;
  private final ZoneId zone;

  public SettingsTexts(Messages messages, ZoneId zone) {
    this.messages = messages;
    this.zone = zone;
  }

  // --- Export ------------------------------------------------------------------

  /**
   * Returns one line about an export.
   *
   * @param file the one that was chosen
   */
  public String exported(SettingsOutcome outcome, Path file) {
    return switch (outcome) {
      case SettingsOutcome.Exported done when done.counts().isEmpty() ->
          messages.text("settings.exported.nothing");
      case SettingsOutcome.Exported done -> messages.text("settings.exported", counts(done));
      default -> messages.text("settings.not-exported", whyNotExported(outcome, file));
    };
  }

  private String counts(SettingsOutcome.Exported done) {
    return done.counts().entrySet().stream()
        .map(this::count)
        .collect(Collectors.joining(SEPARATOR));
  }

  private String count(Map.Entry<SettingsPart, Integer> part) {
    return switch (part.getKey()) {
      case PREFERENCES, STYLESHEET, ARRANGEMENT ->
          messages.text("settings.count." + part.getKey().word());
      case PALETTES, PINNED ->
          messages.count("settings.count." + part.getKey().word(), part.getValue());
    };
  }

  /** Returns what an export has left out, and why; empty if it has everything. */
  public String leftOut(SettingsOutcome.Exported done) {
    List<String> lines = new ArrayList<>();
    if (done.palettes() > 0) {
      lines.add(messages.count("settings.left-out.palettes", done.palettes()));
    }
    done.stylesheet()
        .ifPresent(why -> lines.add(messages.text("settings.left-out.stylesheet." + key(why))));
    return String.join("\n", lines);
  }

  private String whyNotExported(SettingsOutcome outcome, Path file) {
    return switch (outcome) {
      case SettingsOutcome.Refused(Phrase why, _) -> Phrases.text(why, messages);
      case SettingsOutcome.NotExported(var reason) when reason == ExportFile.Reason.FILE_NAME ->
          Phrases.ofName(file, messages)
              .orElseGet(() -> messages.text("report.reason." + key(reason)));
      default -> messages.text(reasonKey(outcome));
    };
  }

  /** Returns what the user can do about an export that was not made. */
  public String exportHelp(SettingsOutcome outcome, Path file) {
    return switch (outcome) {
      case SettingsOutcome.Refused(_, var problems) ->
          messages.text(problems.isEmpty() ? "settings.nothing-written" : "settings.help.mend");
      case SettingsOutcome.NotExported(var reason) when reason == ExportFile.Reason.ORG_NAME ->
          messages.text("settings.help.org-name", file);
      case SettingsOutcome.NotStarted(var reason) when key(reason).equals("closed") ->
          messages.text("settings.nothing-written");
      default -> messages.text(reasonKey(outcome).replace(".reason.", ".help."), file);
    };
  }

  /** The words are those of the export of a report, which the same rules forbid. */
  private static String reasonKey(SettingsOutcome outcome) {
    String key =
        switch (outcome) {
          case SettingsOutcome.NotExported(var reason) -> key(reason);
          case SettingsOutcome.ExportFailed(boolean certain) ->
              certain ? "not-written" : "not-confirmed";
          case SettingsOutcome.NotStarted(var reason) -> key(reason);
          case SettingsOutcome.Exported _,
              SettingsOutcome.Imported _,
              SettingsOutcome.Refused _,
              SettingsOutcome.Failed _ ->
              throw new IllegalArgumentException("no such reason");
        };
    return (key.equals("closed") ? "settings.reason." : "report.reason.") + key;
  }

  // --- Where a file comes from ---------------------------------------------------

  /** Returns where a file comes from, as far as it says so; empty if it says nothing. */
  public Optional<String> origin(SettingsFile.Head head) {
    if (head.orgami().isEmpty() && head.exported().isEmpty() && head.system().isEmpty()) {
      return Optional.empty();
    }
    String text =
        head.orgami()
            .filter(version -> VERSION.matcher(version).matches())
            .map(version -> messages.text("settings.origin.version", version))
            .orElseGet(() -> messages.text("settings.origin.orgami"));
    if (head.exported().isPresent()) {
      var day = head.exported().get().atZone(zone).toLocalDate();
      text = messages.text("settings.origin.day", text, new DateWords(messages, day).inFull(day));
    }
    if (head.system().isPresent()) {
      String system =
          switch (head.system().get()) {
            case MACOS -> "macOS";
            case LINUX -> "Linux";
            case WINDOWS -> "Windows";
          };
      text = messages.text("settings.origin.system", text, system);
    }
    return Optional.of(text);
  }

  // --- The review -------------------------------------------------------------------

  /** Returns what the preferences of a plan change, which they must be a part of. */
  String changes(ImportPlan plan) {
    if (!plan.changes().isEmpty()) {
      return messages.count("settings.changes", plan.changes().size());
    }
    ImportPlan.NewPreferences now = plan.preferences().orElseThrow();
    return messages.text(
        now.expected().equals(Optional.of(now.text()))
            ? "settings.changes.none"
            : "settings.changes.comments");
  }

  String palettes(ImportPlan plan) {
    List<String> parts = new ArrayList<>();
    parts.add(messages.count("settings.count.palettes", plan.palettes().size()));
    for (Effect effect : List.of(Effect.REPLACES, Effect.SAME)) {
      long count = plan.palettes().stream().filter(one -> one.effect() == effect).count();
      if (count > 0) {
        parts.add(messages.count("settings.palettes." + key(effect), count));
      }
    }
    return String.join(SEPARATOR, parts);
  }

  /** Returns what becomes of the stylesheet, which must be a part of the plan. */
  String stylesheet(ImportPlan plan) {
    return switch (plan.sheetFate()) {
      case WRITTEN, WRITTEN_BESIDE ->
          messages.text(
              "settings.stylesheet." + key(plan.sheetFate()) + "." + key(plan.sheetEffect()),
              plan.stylesheet().orElseThrow().name());
      case NONE, HERE, NOT_WITHOUT_PREFERENCES ->
          messages.text("settings.stylesheet." + key(plan.sheetFate()));
    };
  }

  String pinned(ImportPlan plan) {
    return messages.count("settings.pinned", plan.pinned().orElseThrow().size());
  }

  /** Returns what applies only when orgami is opened again; empty if everything does at once. */
  public String atNextStart(Set<AtNextStart> later) {
    return later.isEmpty()
        ? ""
        : messages.text(
            "settings.next-start",
            later.stream()
                .map(one -> messages.text("settings.next-start." + key(one)))
                .collect(Collectors.joining(SEPARATOR)));
  }

  // --- How an import ends ------------------------------------------------------------

  /**
   * Returns one line about an import or a restore.
   *
   * @param restore whether it is a restore
   */
  public String imported(SettingsOutcome outcome, boolean restore) {
    String key = restore ? "restored" : "imported";
    return switch (outcome) {
      case SettingsOutcome.Imported _ -> messages.text("settings." + key);
      case SettingsOutcome.Failed(Phrase why, ImportOutcome soFar) ->
          messages.text(
              "settings." + (soFar.hasChanged() ? "partly-" : "not-") + key,
              Phrases.text(why, messages));
      case SettingsOutcome.Refused(Phrase why, _) ->
          messages.text("settings.not-" + key, Phrases.text(why, messages));
      default -> messages.text("settings.not-" + key, messages.text(reasonKey(outcome)));
    };
  }

  /** Returns what else there is to know of an import or a restore that did not do everything. */
  public String importHelp(SettingsOutcome outcome) {
    return switch (outcome) {
      case SettingsOutcome.Failed(_, ImportOutcome soFar) when soFar.hasChanged() ->
          messages.text(
              "settings.written",
              soFar.written().stream()
                  .map(ImportOutcome.Written::step)
                  .filter(step -> step != ImportOutcome.Step.FORMER)
                  .distinct()
                  .map(step -> messages.text("settings.step." + key(step)))
                  .collect(Collectors.joining(SEPARATOR)));
      case SettingsOutcome.NotStarted(var reason) when key(reason).equals("defect") ->
          messages.text("settings.help.defect");
      default -> messages.text("settings.nothing-written");
    };
  }

  /** Returns the question before the settings of a moment are put back. */
  public String restoreQuestion(Instant kept) {
    var time = kept.atZone(zone).toLocalDateTime();
    var day = time.toLocalDate();
    return messages.text(
        "settings.restore.title",
        messages.text(
            "settings.restore.moment",
            new DateWords(messages, day).inFull(day),
            new ClockWords(messages, day).time(time)));
  }

  // --- A file that cannot be imported ---------------------------------------------------

  /** Returns a reason as a sentence of its own. */
  String sentence(Phrase why) {
    String text = Phrases.text(why, messages);
    return text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1) + ".";
  }

  String problem(PreferenceProblem problem) {
    return messages.text(
        "problems.preferences.error",
        problem.line(),
        problem.column(),
        Phrases.withPath(problem, messages));
  }

  private static String key(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
