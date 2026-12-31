package orgami.app.model;

import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.model.DiagnosticFacts.Fact;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncRecord.NotStarted;
import orgami.app.session.SyncRecord.Ran;
import orgami.app.write.Incident;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.store.LogValue;

/**
 * The text that a user joins to the report of a bug. Its words are English whatever the language of
 * the interface is: whoever corrects the bug reads them.
 */
public final class DiagnosticReport {
  private DiagnosticReport() {}

  /** Writes the facts. */
  public static String of(DiagnosticFacts facts) {
    StringBuilder text = new StringBuilder("orgami diagnostics\n");
    line(text, "time", facts.time().toString());

    title(text, "versions");
    line(text, "orgami", facts.versions().application());
    line(text, "java", facts.versions().java());
    line(text, "javafx", facts.versions().javafx());
    line(text, "system", facts.versions().system());

    title(text, "interface");
    line(text, "language", word(facts.language()));
    line(text, "theme", word(facts.theme()));
    line(text, "colors", facts.dark() ? "dark" : "light");

    title(text, "settings");
    for (SettingsSummary.Section section : facts.settings()) {
      line(
          text,
          section.name(),
          Stream.concat(
                  Stream.of(section.isDefault() ? "default" : "changed"),
                  section.facts().stream().map(fact -> fact.name() + "=" + fact.value()))
              .collect(Collectors.joining(" ")));
    }

    title(text, "counts");
    for (Fact count : facts.counts()) {
      line(text, count.name(), count.value().toString());
    }

    title(text, "refusals and failures");
    for (Incident incident : facts.incidents()) {
      line(text, incident.time() + " " + incident.operation(), incident.code().toString());
    }
    none(text, facts.incidents());

    title(text, "synchronisations");
    for (SyncRecord record : facts.syncs()) {
      line(text, record.time().toString(), describe(record));
    }
    none(text, facts.syncs());

    title(text, "log");
    facts.log().forEach(line -> text.append(line).append('\n'));
    none(text, facts.log());
    return text.toString();
  }

  /** The files that it is about and the messages of git are left out. */
  private static String describe(SyncRecord record) {
    String end =
        switch (record.end()) {
          case NotStarted(SyncRecord.Reason reason) -> "not started " + LogValue.code(reason);
          case Ran(SyncResult result) ->
              LogValue.code(result.outcome())
                  + result.failure().map(DiagnosticReport::describe).orElse("")
                  + result.lock().map(lock -> ", index.lock " + LogValue.code(lock)).orElse("");
        };
    String why =
        switch (record.kind()) {
          case ASKED, ASKED_WITHOUT_REMOTE -> "";
          case MARKED -> "marked, ";
          case BY_ITSELF -> "by itself, ";
        };
    return why
        + end
        + Stream.of(SyncStep.values())
            .filter(record.durations()::containsKey)
            .map(step -> "; " + word(step) + " " + LogValue.duration(record.durations().get(step)))
            .collect(Collectors.joining());
  }

  private static String describe(StepResult.Failed failure) {
    OptionalInt exit = failure.exitCode();
    return " at "
        + word(failure.step())
        + ": "
        + LogValue.code(failure.reason())
        + (exit.isPresent() ? ", exit code " + exit.getAsInt() : "");
  }

  private static String word(Enum<?> constant) {
    return constant.name().toLowerCase(Locale.ROOT);
  }

  private static void title(StringBuilder text, String title) {
    text.append("\n[").append(title).append("]\n");
  }

  private static void line(StringBuilder text, String name, String value) {
    text.append(name).append(": ").append(value).append('\n');
  }

  private static void none(StringBuilder text, List<?> things) {
    if (things.isEmpty()) {
      text.append("none\n");
    }
  }
}
