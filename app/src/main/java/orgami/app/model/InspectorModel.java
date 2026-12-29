package orgami.app.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.TagMark;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.PriorityRange;
import orgami.engine.settings.Settings;
import orgami.engine.settings.TagSettings;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.logbook.LogNote;
import orgami.orgcore.logbook.LogRecord;
import orgami.orgcore.logbook.Logbook;
import orgami.orgcore.logbook.PlanningChange;
import orgami.orgcore.logbook.StateChange;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PlainList;
import orgami.store.ReadOnlyReason;

/**
 * Everything that the inspector shows of one entry. Immutable; made in the background from the
 * state of the session, and only from there.
 *
 * @param entry what a change of a field is for
 * @param obstacles why nothing of the entry can be changed; empty if it can
 * @param title as Org writes it
 * @param state the current keyword
 * @param states the keywords that the file accepts, in order, each once
 * @param priorities those to choose from; the entry may have another one
 * @param ownTags in order
 * @param offeredTags what to choose from: the persistent tags of the preferences, then those of the
 *     file
 * @param properties those of the entry, in order, without its identifier
 * @param addable properties that the preferences declare and the entry does not have
 * @param log the changes, notes and clocks that the entry keeps, in text order
 * @param path the titles of the entries that contain it, the outermost first
 * @param source the text of the entry itself, as it is in the file
 */
public record InspectorModel(
    SelectedEntry entry,
    List<ReadOnlyReason> obstacles,
    String title,
    Optional<KeywordMark> state,
    List<KeywordMark> states,
    Optional<PriorityChoice> priority,
    List<PriorityChoice> priorities,
    List<TagMark> ownTags,
    List<TagMark> inheritedTags,
    List<String> offeredTags,
    Optional<DateMark> scheduled,
    Optional<DateMark> deadline,
    Optional<DateMark> closed,
    List<Property> properties,
    List<Property> addable,
    Optional<String> identifier,
    List<LogLine> log,
    String category,
    Path file,
    List<String> path,
    String source) {
  private static final String IDENTIFIER = "ID";
  private static final int MAX_PRIORITIES = 64;

  /**
   * A priority.
   *
   * @param text what the cookie has between {@code [#} and {@code ]}
   * @param value its number for Org, as in {@link PriorityRange}
   */
  public record PriorityChoice(String text, int value) {}

  /**
   * A property.
   *
   * @param key as in the file, or as in the preferences if the entry does not have it
   * @param valid whether the value matches its type
   */
  public record Property(
      String key,
      String label,
      String value,
      PropertyDefinition definition,
      boolean valid,
      boolean readOnly) {
    /** Describes the type only. */
    @Override
    public String toString() {
      return "Property[" + definition + "]";
    }
  }

  /**
   * What Org has recorded about one event.
   *
   * @param when the date and the time
   * @param note what the user wrote then; may be empty
   */
  public record LogLine(String text, String when, String note) {
    /** Describes the size only. */
    @Override
    public String toString() {
      return "LogLine[note=" + note.length() + "]";
    }
  }

  public InspectorModel {
    obstacles = List.copyOf(obstacles);
    states = List.copyOf(states);
    priorities = List.copyOf(priorities);
    ownTags = List.copyOf(ownTags);
    inheritedTags = List.copyOf(inheritedTags);
    offeredTags = List.copyOf(offeredTags);
    properties = List.copyOf(properties);
    addable = List.copyOf(addable);
    log = List.copyOf(log);
    path = List.copyOf(path);
  }

  /** Reads an entry. Not on the JavaFX Application Thread. */
  public static InspectorModel of(SelectedEntry selected, SessionState session, Messages messages) {
    Background.requireBackground();
    EntryInfo entry = selected.info();
    Settings settings = entry.file().settings();
    ViewRows rows = new ViewRows(session.preferences(), messages, session.today());
    DateWords words = new DateWords(messages, session.today());
    Map<String, String> spelling = spelling(entry);
    return new InspectorModel(
        selected,
        Optional.ofNullable(session.content().files().get(selected.path()))
            .map(file -> file.readOnlyReasons())
            .orElse(List.of()),
        title(entry),
        entry.keyword().map(word -> ViewRows.keyword(entry, word)),
        states(entry),
        ViewRows.priority(entry)
            .map(cookie -> new PriorityChoice(cookie.text(), PriorityRange.read(cookie.text()))),
        priorities(settings.priorities()),
        entry.ownTags().stream().map(rows::tag).toList(),
        entry.inheritedTags().stream().map(rows::tag).toList(),
        settings.tags().offered().stream().map(TagSettings.Offered::tag).toList(),
        rows.date(entry, DateMark.Kind.SCHEDULED),
        rows.date(entry, DateMark.Kind.DEADLINE),
        rows.date(entry, DateMark.Kind.CLOSED),
        spelling.entrySet().stream()
            .filter(named -> !named.getKey().equals(IDENTIFIER))
            .map(named -> property(entry, named.getValue()))
            .toList(),
        session.preferences().properties().stream()
            .filter(declared -> !spelling.containsKey(Settings.propertyKey(declared.key())))
            .filter(declared -> !Settings.propertyKey(declared.key()).equals(IDENTIFIER))
            .map(declared -> property(entry, declared.key()))
            .toList(),
        entry.ownProperty(IDENTIFIER).map(PropertyValue::text).filter(id -> !id.isBlank()),
        log(entry, words, messages),
        entry.category(),
        selected.path(),
        entry.outlinePath(),
        entry.file().document().source().text(entry.entry().ownSpan()));
  }

  /** The keywords that a file accepts, each once. */
  public static List<KeywordMark> states(EntryInfo entry) {
    TodoKeywords keywords = entry.file().settings().keywords();
    return new LinkedHashSet<>(keywords.words())
        .stream().map(word -> ViewRows.keyword(entry, word)).toList();
  }

  /** For Org the word that comments an entry out is a part of the title: to change it keeps it. */
  private static String title(EntryInfo entry) {
    return Stream.concat(
            entry
                .entry()
                .headline()
                .commentKeyword()
                .map(entry.file().document().source()::text)
                .stream(),
            Stream.of(entry.title()).filter(text -> !text.isEmpty()))
        .reduce((word, title) -> word + " " + title)
        .orElse("");
  }

  private static List<PriorityChoice> priorities(PriorityRange range) {
    List<PriorityChoice> all = new ArrayList<>();
    // A file may ask for any range.
    int last = (int) Math.min(range.lowest(), range.highest() + (long) MAX_PRIORITIES - 1);
    for (int value = range.highest(); value <= last; value++) {
      // Org writes numbers up to 64 as such, and the others as characters.
      all.add(
          new PriorityChoice(
              value > 64 ? Character.toString(value) : Integer.toString(value), value));
    }
    return all;
  }

  /** The names of the drawer by their form in upper case, in order. */
  private static Map<String, String> spelling(EntryInfo entry) {
    Map<String, String> names = new LinkedHashMap<>();
    SourceText source = entry.file().document().source();
    entry
        .entry()
        .propertyDrawer()
        .ifPresent(drawer -> {
          for (NodeProperty property : drawer.properties()) {
            property
                .name(source)
                .map(source::text)
                .ifPresent(name -> names.putIfAbsent(Settings.propertyKey(name), name));
          }
        });
    return names;
  }

  private static Property property(EntryInfo entry, String key) {
    PropertyDefinition definition = PropertyDefinition.of(entry, key);
    Optional<TypedProperty> declared = entry.file().settings().property(key);
    String value = entry.ownProperty(key).map(PropertyValue::text).orElse("");
    return new Property(
        key,
        declared.map(TypedProperty::label).orElse(key),
        value,
        definition,
        definition.parse(value).isPresent(),
        declared.map(TypedProperty::readOnly).orElse(false));
  }

  // --- The log ---------------------------------------------------------------

  private static List<LogLine> log(EntryInfo entry, DateWords words, Messages messages) {
    SourceText source = entry.file().document().source();
    List<LogLine> lines = new ArrayList<>();
    entry
        .entry()
        .section()
        .ifPresent(section -> {
          for (Element element : section.elements()) {
            if (element instanceof Drawer drawer) {
              drawer.elements().forEach(inside -> add(inside, source, words, messages, lines));
            } else {
              add(element, source, words, messages, lines);
            }
          }
        });
    return lines;
  }

  private static void add(
      Element element, SourceText source, DateWords words, Messages messages, List<LogLine> lines) {
    if (element instanceof Clock clock) {
      Optional<String> duration = clock.duration().map(source::text);
      lines.add(
          new LogLine(
              duration
                  .map(time -> messages.text("log.clock", time))
                  .orElseGet(() -> messages.text("log.clock.running")),
              clock.timestamp().map(at -> when(at.value(), words, messages)).orElse(""),
              ""));
    } else if (element instanceof PlainList list) {
      list.items().stream()
          .map(item -> Logbook.record(source, item))
          .flatMap(Optional::stream)
          .map(record -> line(record, source, words, messages))
          .forEach(lines::add);
    }
  }

  private static LogLine line(
      LogRecord record, SourceText source, DateWords words, Messages messages) {
    String text =
        switch (record) {
          case StateChange change ->
              change.to().isPresent()
                  ? change.from().isPresent()
                      ? messages.text(
                          "log.state",
                          source.text(change.from().get()),
                          source.text(change.to().get()))
                      : messages.text("log.state.first", source.text(change.to().get()))
                  : messages.text("log.state.none", change.from().map(source::text).orElse(""));
          case PlanningChange change ->
              messages.text(
                  switch (change.kind()) {
                    case RESCHEDULED -> "log.rescheduled";
                    case SCHEDULE_REMOVED -> "log.schedule-removed";
                    case DEADLINE_CHANGED -> "log.deadline-changed";
                    case DEADLINE_REMOVED -> "log.deadline-removed";
                  },
                  when(change.before().value(), words, messages));
          // The words are those of the file.
          case LogNote note ->
              note.label().map(source::text).orElseGet(() -> messages.text("log.note"));
        };
    return new LogLine(text, when(record.at().value(), words, messages), record.noteText(source));
  }

  private static String when(OrgTimestamp timestamp, DateWords words, Messages messages) {
    return switch (timestamp) {
      case DateStamp stamp -> when(stamp, words, messages);
      case DateRange range ->
          range.start().date().equals(range.end().date())
                  && range.start().start().isPresent()
                  && range.end().start().isPresent()
              ? messages.text(
                  "date.with-time",
                  day(range.start(), words),
                  words.time(range.start().start().get(), range.end().start()))
              : messages.text(
                  "time.range",
                  when(range.start(), words, messages),
                  when(range.end(), words, messages));
      default -> timestamp.format();
    };
  }

  private static String when(DateStamp stamp, DateWords words, Messages messages) {
    return stamp
        .start()
        .map(time ->
            messages.text("date.with-time", day(stamp, words), words.time(time, stamp.end())))
        .orElseGet(() -> day(stamp, words));
  }

  private static String day(DateStamp stamp, DateWords words) {
    return stamp.date().toLocalDate().map(words::relative).orElseGet(stamp::format);
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "InspectorModel[" + entry + "]";
  }
}
