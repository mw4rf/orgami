package orgami.app.views;

import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.store.StartUp;
import orgami.store.WriteDetails;

/** Words for what is known of a write. */
public final class WriteTexts {
  private WriteTexts() {}

  /** Returns the name of an operation; one that is not known here is given as it is. */
  public static String operation(String name, Messages messages) {
    return messages.find("operation.name." + name).orElse(name);
  }

  /**
   * Says what a stop of the application has left of a command.
   *
   * @param name gives the name of a file
   */
  public static String stopped(
      StartUp.Stopped command, Function<Path, String> name, Messages messages) {
    String operation = operation(command.operation(), messages);
    List<String> lines = new ArrayList<>();
    lines.add(
        messages.text(
            "session.problem.command-stopped.text",
            switch (command.course()) {
              case CHANGE -> operation;
              case UNDO -> messages.text("stopped.undo", operation);
              case REDO -> messages.text("stopped.redo", operation);
            }));
    for (StartUp.State state : StartUp.State.values()) {
      String files =
          command.files().stream()
              .filter(file -> file.state() == state)
              .map(file -> name.apply(file.file()))
              .collect(Collectors.joining(", "));
      if (!files.isEmpty()) {
        lines.add(
            messages.text(
                switch (state) {
                  case WRITTEN -> "stopped.written";
                  case PARTLY_WRITTEN -> "stopped.partly-written";
                  case NOT_WRITTEN -> "stopped.not-written";
                  case UNKNOWN -> "stopped.unknown";
                },
                files));
      }
    }
    // A clock is not in two files: one was stopped and the other not started.
    if (!command.operation().startsWith("clock-")) {
      command
          .halfPairs()
          .forEach(half ->
              lines.add(
                  messages.text(
                      "stopped.half", name.apply(half.first()), name.apply(half.second()))));
    }
    lines.add(messages.text("stopped.left"));
    return String.join("\n", lines);
  }

  /** Returns a date with its time, to the second: writes may follow one another. */
  static String time(ZonedDateTime time, Messages messages) {
    return messages.text(
        "date.with-time",
        new DateWords(messages, time.toLocalDate()).full(time.toLocalDate()),
        String.format(
            Locale.ROOT, "%d:%02d:%02d", time.getHour(), time.getMinute(), time.getSecond()));
  }

  /** Returns the time, the place and the contents of a write, a line for each. */
  public static List<String> facts(WriteDetails details, ZonedDateTime time, Messages messages) {
    return List.of(
        time(time, messages),
        details.file().toString(),
        messages.text(
            "change.before",
            details.creation()
                ? messages.text("change.no-file")
                : messages.count("count.bytes", details.before().size())
                    + ", "
                    + details.before().sha256()),
        messages.text(
            "change.after",
            messages.count("count.bytes", details.after().size())
                + ", "
                + details.after().sha256()));
  }
}
