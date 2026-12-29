package orgami.app.views;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.store.WriteDetails;

/** Words for what is known of a write. */
public final class WriteTexts {
  private WriteTexts() {}

  /** Returns the name of an operation; one that is not known here is given as it is. */
  public static String operation(String name, Messages messages) {
    return messages.find("operation.name." + name).orElse(name);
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
