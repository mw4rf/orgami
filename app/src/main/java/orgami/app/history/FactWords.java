package orgami.app.history;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.app.editor.LineMarks.Label;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.engine.history.ChangedEntry;
import orgami.engine.history.EntryEvent;
import orgami.engine.history.EntryFact;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;

/**
 * Says what changed in an entry, as the labels at the end of its heading. The words are those of
 * Org; the states, the tags and the names of the properties are those of the file. Immutable.
 */
final class FactWords {
  /** A longer title is cut in a label, and is whole for a screen reader. */
  private static final int LONGEST = 32;

  private static final Pattern CLOCK = Pattern.compile("(?i)CLOCK:.*");

  /** What Org writes before a note, in English whatever the language is. */
  private static final Pattern NOTE = Pattern.compile("[-+*] Note taken on .*");

  private final Messages messages;
  private final DateWords dates;

  FactWords(Messages messages, LocalDate today) {
    this.messages = messages;
    this.dates = new DateWords(messages, today);
  }

  /**
   * The labels of an entry that is in the text.
   *
   * @param newLines the lines of the entry, the entries in it left out, that are not as they were
   */
  List<Label> labels(ChangedEntry entry, List<String> newLines) {
    return switch (entry) {
      case ChangedEntry.Added _ -> List.of(plain("history.marks.new"));
      case ChangedEntry.Removed _ -> List.of();
      case ChangedEntry.Changed changed -> {
        // A change of state or of a date is what the log says too.
        boolean told =
            changed.facts().stream()
                .anyMatch(
                    fact -> fact instanceof EntryFact.State || fact instanceof EntryFact.Planned);
        yield changed.facts().stream()
            .flatMap(fact ->
                fact instanceof EntryFact.Log ? log(newLines, told).stream() : of(fact).stream())
            .toList();
      }
    };
  }

  private List<Label> of(EntryFact fact) {
    return switch (fact) {
      case EntryFact.State(var from, var to) -> List.of(change("state", from, to));
      case EntryFact.Priority(var from, var to) -> List.of(change("priority", from, to));
      case EntryFact.Tags(List<String> added, List<String> removed) ->
          Stream.concat(
                  added.stream().map(tag -> named("history.marks.tag.added", tag)),
                  removed.stream().map(tag -> named("history.marks.tag.removed", tag)))
              .toList();
      case EntryFact.Planned planned -> List.of(planned(planned));
      case EntryFact.Property(String name, var _, var to) ->
          List.of(
              named(
                  to.isPresent() ? "history.marks.property" : "history.marks.property.none", name));
      case EntryFact.Title(String from, String _) ->
          List.of(
              new Label(
                  messages.text("history.marks.title"),
                  messages.text("history.marks.title.spoken", from)));
      case EntryFact.Level(int from, int to) ->
          List.of(plain(to < from ? "history.marks.promoted" : "history.marks.demoted"));
      case EntryFact.Moved(List<String> from, List<String> to) -> List.of(moved(from, to));
      case EntryFact.Log _, EntryFact.Body _ -> List.of();
    };
  }

  /** What happened to an entry, as its history tells it. */
  List<Label> labels(EntryEvent.What what) {
    return switch (what) {
      case EntryEvent.What.Made _ -> List.of(plain("history.entry.made"));
      case EntryEvent.What.Changed(EntryFact.Body _) -> List.of(plain("history.entry.text"));
      case EntryEvent.What.Changed(EntryFact fact) -> of(fact);
      case EntryEvent.What.Moved(Optional<String> file, List<String> from, List<String> to) ->
          List.of(
              file.map(path ->
                      named("history.entry.from-file", path.substring(path.lastIndexOf('/') + 1)))
                  .orElseGet(() -> moved(from, to)));
    };
  }

  private Label plain(String key) {
    String text = messages.text(key);
    return new Label(text, text);
  }

  private Label named(String key, String name) {
    return new Label(messages.text(key, cut(name)), messages.text(key + ".spoken", name));
  }

  private static String cut(String name) {
    return name.length() <= LONGEST ? name : name.substring(0, LONGEST - 1).stripTrailing() + "…";
  }

  private Label change(String what, Optional<String> from, Optional<String> to) {
    String key = "history.marks." + what;
    if (from.isPresent() && to.isPresent()) {
      return new Label(
          messages.text(key, from.get(), to.get()),
          messages.text(key + ".spoken", from.get(), to.get()));
    }
    String text =
        to.map(now -> messages.text(key + ".set", now))
            .orElseGet(() -> messages.text(key + ".none", from.orElseThrow()));
    return new Label(text, text);
  }

  private Label moved(List<String> from, List<String> to) {
    if (from.equals(to)) {
      return plain("history.marks.moved");
    }
    return from.isEmpty()
        ? plain("history.marks.moved.top")
        : named("history.marks.moved.from", from.getLast());
  }

  private Label planned(EntryFact.Planned planned) {
    String name =
        messages.text(
            switch (planned.which()) {
              case SCHEDULED -> "history.marks.scheduled";
              case DEADLINE -> "history.marks.deadline";
              case CLOSED -> "history.marks.closed";
            });
    Optional<String> from = planned.from().map(this::date);
    Optional<String> to = planned.to().map(this::date);
    if (from.isEmpty() || to.isEmpty()) {
      String key = to.isPresent() ? "history.marks.date.set" : "history.marks.date.none";
      String text = messages.text(key, name, to.isPresent() ? to.get() : from.get());
      return new Label(text, text);
    }
    if (from.equals(to)) {
      // A repeater, a delay or the brackets: as they are written.
      from = planned.from();
      to = planned.to();
    }
    return new Label(
        messages.text("history.marks.date", name, shorter(from.get(), to.get()), to.get()),
        messages.text("history.marks.date.spoken", name, from.get(), to.get()));
  }

  /** A day without its month if the other one has the same: "12", before "15 Dec". */
  private static String shorter(String from, String to) {
    int space = from.indexOf(' ');
    int other = to.indexOf(' ');
    boolean figures = space > 0 && from.substring(0, space).chars().allMatch(Character::isDigit);
    return figures && other > 0 && from.substring(space).equals(to.substring(other))
        ? from.substring(0, space)
        : from;
  }

  private String date(String stamp) {
    return OrgTimestamp.parse(stamp)
        .filter(DateStamp.class::isInstance)
        .map(DateStamp.class::cast)
        .flatMap(one ->
            one.date()
                .toLocalDate()
                .map(day -> {
                  String date = dates.date(day);
                  return one.start()
                      .map(start ->
                          messages.text("history.when", date, dates.time(start, one.end())))
                      .orElse(date);
                }))
        .orElse(stamp);
  }

  private List<Label> log(List<String> newLines, boolean told) {
    List<Label> labels = new ArrayList<>();
    if (newLines.stream().anyMatch(line -> CLOCK.matcher(line.strip()).matches())) {
      labels.add(plain("history.marks.clocked"));
    }
    if (newLines.stream().anyMatch(line -> NOTE.matcher(line.strip()).matches())) {
      labels.add(plain("history.marks.note"));
    }
    if (labels.isEmpty() && !told) {
      labels.add(plain("history.marks.log"));
    }
    return labels;
  }
}
