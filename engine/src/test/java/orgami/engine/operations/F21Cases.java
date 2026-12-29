package orgami.engine.operations;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.CapturePreferences.DateChoice;
import orgami.engine.preferences.CapturePreferences.Target;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.FormatPreferences.BlankBeforeEntry;

/**
 * F21: {@link CreateFile}. The cases show it through captures. What a capture writes is F11; the
 * few shapes of these cases are put together here.
 */
final class F21Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F21";
  }

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of(
        "org-capture",
        (step, files) -> {
          Template template =
              files.preferences().capture().templates().stream()
                  .filter(one -> one.key().equals(java.util.Optional.of(step.text(1))))
                  .findFirst()
                  .orElseThrow();
          boolean blank =
              files.preferences().format().blankBeforeNewEntry() == BlankBeforeEntry.ALWAYS;
          return switch (template.target()) {
            case Target.InFile(String path, List<String> outline) when outline.isEmpty() ->
                List.of(create(path, (blank ? "\n" : "") + entry(1, template, step)));
            case Target.InDateTree(String path) ->
                List.of(create(path, tree(step.time()) + entry(4, template, step)));
            case Target other -> throw new AssertionError("no case of F21 has " + other);
          };
        });
  }

  private static FileChange create(String path, String text) {
    return FileChange.onFile(path, new CreateFile(text));
  }

  private static String entry(int level, Template template, Step step) {
    String title = step.input().orElseThrow().replaceFirst(" RET$", "");
    String keyword = template.keyword().map(word -> word + " ").orElse("");
    String scheduled =
        template.scheduled() == DateChoice.TODAY
            ? "SCHEDULED: <" + date(step.time(), "uuuu-MM-dd EEE") + ">\n"
            : "";
    String body = template.body().isEmpty() ? "" : template.body() + "\n";
    return "*".repeat(level) + " " + keyword + title + "\n" + scheduled + body;
  }

  private static String tree(LocalDateTime time) {
    return "\n* "
        + date(time, "uuuu")
        + "\n** "
        + date(time, "uuuu-MM MMMM")
        + "\n*** "
        + date(time, "uuuu-MM-dd EEEE")
        + "\n";
  }

  private static String date(LocalDateTime time, String pattern) {
    return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).format(time);
  }

  @Override
  public Map<String, String> notReplayed() {
    return Map.of(
        "capture-new-file-in-new-directory",
        "the coordinator refuses to create a directory, see CreateFileTest",
        "capture-new-file-path",
        "the capture refuses, and no file is to be created");
  }
}
