package orgami.engine.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.engine.agenda.AgendaFile;
import orgami.engine.agenda.Habit;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.InlineTimestamps;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.Preferences;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.PropertyLine;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.FileKeyword;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.Trees;

/** The diagnostics that need one file only. */
public final class FileDiagnostics {
  private FileDiagnostics() {}

  /** Returns what there is to say about a file, kind by kind, each in text order. */
  public static List<Diagnostic> of(FileOutline outline, Preferences preferences) {
    OrgFile file = outline.file();
    List<Diagnostic> found = new ArrayList<>();
    for (Span value : file.settings().setupFiles()) {
      found.add(Diagnostic.at(Kind.SETUP_FILE_IGNORED, file, value));
    }
    found.addAll(invalidFileProperties(outline));
    for (EntryInfo entry : outline.entries()) {
      for (String key : entry.propertyKeys()) {
        if (!isValid(entry, key)) {
          found.add(
              Diagnostic.at(Kind.INVALID_PROPERTY, file, entry.propertyPlace(key).orElseThrow()));
        }
      }
    }
    found.addAll(unknownTags(outline));
    found.addAll(planningInBody(file));
    found.addAll(letterCase(outline));
    found.addAll(dayNames(outline, preferences));
    found.addAll(diaryExpressions(outline, preferences));
    found.addAll(unreadableHabits(outline));
    for (Span expression : new TagLineWords(file).expressions()) {
      found.add(Diagnostic.at(Kind.TAG_EXPRESSION, file, expression));
    }
    return Collections.unmodifiableList(found);
  }

  /** Checks the drawer before the first headline and the {@code #+PROPERTY:} lines. */
  private static List<Diagnostic> invalidFileProperties(FileOutline outline) {
    OrgFile file = outline.file();
    List<Diagnostic> found = new ArrayList<>();
    for (String key : outline.propertyKeys()) {
      if (!isValid(outline, key, outline.property(key).orElse(""))) {
        found.add(
            Diagnostic.at(Kind.INVALID_PROPERTY, file, outline.propertyPlace(key).orElseThrow()));
      }
    }
    // A line "KEY+" adds to the value, so what counts is the value up to there.
    Map<String, String> values = new HashMap<>();
    for (PropertyLine line : PropertyLine.all(file.document())) {
      String value =
          line.appended()
              ? values.merge(line.key(), line.value(), (old, more) -> old + " " + more)
              : line.value();
      values.put(line.key(), value);
      if (!isValid(outline, line.key(), value)) {
        found.add(Diagnostic.at(Kind.INVALID_PROPERTY, file, line.place()));
      }
    }
    return found;
  }

  private static boolean isValid(FileOutline outline, String key, String value) {
    return value.isEmpty()
        || value.equals("nil")
        || PropertyDefinition.of(outline, key).parse(value).isPresent();
  }

  private static List<Diagnostic> planningInBody(OrgFile file) {
    return Trees.all(file.document(), Paragraph.class).stream()
        .flatMap(paragraph -> PlanningInBody.of(file.document().source(), paragraph).stream())
        .map(line -> Diagnostic.at(Kind.PLANNING_IN_BODY, file, line))
        .toList();
  }

  /** Finds what the commands of Org read and its agenda does not. */
  private static List<Diagnostic> letterCase(FileOutline outline) {
    OrgFile file = outline.file();
    SourceText source = file.document().source();
    List<Diagnostic> found = new ArrayList<>();
    for (EntryInfo entry : outline.entries()) {
      entry
          .entry()
          .headline()
          .priority()
          .filter(cookie -> Character.isLowerCase(source.charAt(cookie.start() + 2)))
          .ifPresent(cookie -> found.add(Diagnostic.at(Kind.PRIORITY_LETTER_CASE, file, cookie)));
      entry
          .entry()
          .planning()
          .flatMap(FileDiagnostics::unseenDates)
          .ifPresent(dates -> found.add(Diagnostic.at(Kind.PLANNING_LETTER_CASE, file, dates)));
    }
    return found;
  }

  /** Returns the part of a planning line from the first date that the agenda misses to the last. */
  private static Optional<Span> unseenDates(PlanningLine line) {
    List<PlanningPair> seen = line.agendaPairs();
    List<PlanningPair> unseen =
        line.pairs().stream()
            .filter(pair -> pair.timestamp().isPresent() && !seen.contains(pair))
            .toList();
    return unseen.isEmpty()
        ? Optional.empty()
        : Optional.of(new Span(unseen.getFirst().span().start(), unseen.getLast().span().end()));
  }

  /**
   * Looks at planning and clock lines, where the agenda reads timestamps, and at the values of
   * keyword lines, such as {@code #+DATE:}.
   */
  private static List<Diagnostic> dayNames(FileOutline outline, Preferences preferences) {
    OrgFile file = outline.file();
    SourceText source = file.document().source();
    DayNames names = new DayNames(preferences.format().dayNames());
    List<Span> wrong = new ArrayList<>();
    for (TimestampNode node : Trees.all(file.document(), TimestampNode.class)) {
      wrong.addAll(names.wrong(source, node.span(), node.value()));
    }
    List<InlineTimestamp> inline = new ArrayList<>();
    file.document()
        .zerothSection()
        .ifPresent(section -> inline.addAll(InlineTimestamps.in(source, section)));
    outline.entries().forEach(entry -> inline.addAll(InlineTimestamps.of(entry)));
    for (KeywordLine line : Trees.all(file.document(), KeywordLine.class)) {
      line.value().stream()
          .flatMap(value -> InlineParser.all(source, value).stream())
          .filter(InlineTimestamp.class::isInstance)
          .map(InlineTimestamp.class::cast)
          .forEach(inline::add);
    }
    for (InlineTimestamp stamp : inline) {
      wrong.addAll(names.wrong(source, stamp.span(), stamp.value()));
    }
    return wrong.stream()
        .sorted(Comparator.comparingInt(Span::start))
        .map(name -> Diagnostic.at(Kind.DAY_NAME_MISMATCH, file, name))
        .toList();
  }

  private static List<Diagnostic> diaryExpressions(FileOutline outline, Preferences preferences) {
    OrgFile file = outline.file();
    // Few files have any, and the dates are not looked for in the others.
    return file.document().source().text().contains("%%(")
        ? AgendaFile.of(outline, preferences.agenda())
            .unreadDiaryExpressions(preferences.agenda().diaryDateStyle())
            .stream()
            .sorted(Comparator.comparingInt(Span::start))
            .map(place -> Diagnostic.at(Kind.DIARY_EXPRESSION, file, place))
            .toList()
        : List.of();
  }

  /** A done habit and a hidden one are in no list, so there is nothing to say about them. */
  private static List<Diagnostic> unreadableHabits(FileOutline outline) {
    return outline.entries().stream()
        .filter(entry -> !entry.hidden())
        .filter(entry -> entry.state().filter(EntryInfo.State.DONE::equals).isEmpty())
        .filter(entry -> Habit.of(entry).filter(Habit.Refused.class::isInstance).isPresent())
        .map(entry ->
            Diagnostic.at(
                Kind.UNREADABLE_HABIT,
                outline.file(),
                entry.propertyPlace(Habit.PROPERTY).orElseThrow()))
        .toList();
  }

  /** An empty value is not yet a value, so there is nothing to say about it. */
  private static boolean isValid(EntryInfo entry, String key) {
    Optional<String> value =
        entry.ownProperty(key).map(PropertyValue::text).filter(text -> !text.isEmpty());
    return value.isEmpty() || PropertyDefinition.of(entry, key).parse(value.get()).isPresent();
  }

  /**
   * Finds the tags that neither the preferences nor the file offer, in {@code #+FILETAGS:} then in
   * the headlines. Without any list there is nothing to compare with. The tag that archives a
   * subtree belongs to Org itself.
   */
  private static List<Diagnostic> unknownTags(FileOutline outline) {
    OrgFile file = outline.file();
    Set<String> known = new HashSet<>();
    file.settings().tags().offered().forEach(offered -> known.add(offered.tag()));
    if (known.isEmpty()) {
      return List.of();
    }
    known.add(EntryInfo.ARCHIVE_TAG);
    SourceText source = file.document().source();
    return Stream.concat(
            Trees.all(file.document(), KeywordLine.class).stream()
                .filter(line ->
                    line.fileKeyword(source).filter(FileKeyword.FILETAGS::equals).isPresent())
                .flatMap(line -> line.value().stream())
                .flatMap(value -> fileTags(source, value).stream()),
            outline.entries().stream()
                .flatMap(entry -> entry.entry().headline().tagSpans(source).stream()))
        .filter(tag -> !known.contains(source.text(tag)))
        .map(tag -> Diagnostic.at(Kind.UNKNOWN_TAG, file, tag))
        .toList();
  }

  /** Returns the tags of a value such as {@code :a:b: c}, as the settings of the file read them. */
  private static List<Span> fileTags(SourceText source, Span value) {
    List<Span> tags = new ArrayList<>();
    int start = value.start();
    for (int at = start; at <= value.end(); at++) {
      if (at == value.end() || ": \t\r".indexOf(source.charAt(at)) >= 0) {
        if (start < at) {
          tags.add(new Span(start, at));
        }
        start = at + 1;
      }
    }
    return tags;
  }
}
