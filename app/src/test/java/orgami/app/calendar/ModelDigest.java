package orgami.app.calendar;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.model.ListItem;

/**
 * Everything that the models of the calendar say, in a few characters: what a commit changes in
 * them shows, also when the code that made the former ones is gone.
 */
final class ModelDigest {
  private ModelDigest() {}

  static String of(MonthGridModel model) {
    return digest(
        Stream.concat(
            Stream.of(model.month() + " " + model.today() + rows(model.rows().items())),
            model.days().stream()
                .flatMap(day ->
                    Stream.concat(
                        Stream.of(day.date().toString()),
                        day.items().stream().map(ModelDigest::text)))));
  }

  static String of(TimeGridModel model) {
    return digest(
        Stream.concat(
            Stream.of(hours(model.hours()) + " " + model.today() + rows(model.rows().items())),
            model.days().stream()
                .flatMap(day ->
                    Stream.of(
                            Stream.of(day.date().toString()),
                            day.allDay().stream().map(ModelDigest::text),
                            Stream.of("deadlines"),
                            day.deadlines().stream().map(ModelDigest::text),
                            Stream.of("timed"),
                            day.timed().stream()
                                .map(item ->
                                    item.start() + " " + item.end() + " " + text(item.key())))
                        .flatMap(lines -> lines))));
  }

  /** The preferences of the look, which came later, are no part of the digests. */
  private static String hours(TimeGridModel.Hours hours) {
    return "Hours[start=%d, end=%d, defaultLength=%d]"
        .formatted(hours.start(), hours.end(), hours.defaultLength());
  }

  static String of(YearModel model) {
    // The preferences of the samples have no holiday, and the steps of the colours by default,
    // and no shade.
    return digest(
        Stream.of(
            model
                .toString()
                .replace(", holidays={}", "")
                .replace(", steps=[1, 2, 4, 7]", "")
                .replace(", shaded=[]", "")));
  }

  private static String rows(List<ListItem> items) {
    return items.stream()
        .map(item -> " " + ((ListItem.EntryRow) item).description())
        .collect(Collectors.joining());
  }

  private static String text(GridItem item) {
    return String.join(
        "|",
        item.toString(),
        String.valueOf(item.reason().time()),
        String.valueOf(item.reason().part()),
        String.valueOf(item.reason().repeat()),
        item.time(),
        item.tint().toString(),
        item.description());
  }

  private static String digest(Stream<String> lines) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256")
              .digest(lines.collect(Collectors.joining("\n")).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 8);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
