package orgami.engine.history;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.Settings;
import orgami.orgcore.edit.WordDiff;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.ZerothSection;

/** Finds the facts of the entries that both versions have. */
final class EntryComparison {
  private final Side earlier;
  private final Side later;
  private final EntryPairs pairs;
  private final Moves moves;

  EntryComparison(EntryPairs pairs, Moves moves) {
    this.earlier = pairs.earlierSide();
    this.later = pairs.laterSide();
    this.pairs = pairs;
    this.moves = moves;
  }

  /** Returns what changed in the text before the first headline. */
  static List<EntryFact> top(Document earlier, Document later) {
    List<EntryFact> facts = new ArrayList<>();
    properties(
        facts,
        properties(
            earlier.source(), earlier.zerothSection().flatMap(ZerothSection::propertyDrawer)),
        properties(later.source(), later.zerothSection().flatMap(ZerothSection::propertyDrawer)));
    text(
        facts,
        BodyText.of(earlier.source(), earlier.zerothSection()),
        BodyText.of(later.source(), later.zerothSection()),
        false);
    return facts;
  }

  /** Returns what changed in an entry, by its place in the later version. */
  List<EntryFact> facts(int now) {
    int old = pairs.earlierOf(now).orElseThrow();
    Entry before = earlier.entry(old);
    Entry after = later.entry(now);
    SourceText oldText = earlier.source();
    SourceText newText = later.source();
    List<EntryFact> facts = new ArrayList<>();
    boolean moved = moves.isMoved(now);
    int shift = after.level() - before.level();
    boolean same = oldText.text(before.ownSpan()).equals(newText.text(after.ownSpan()));
    if (!same) {
      Optional<String> oldState = before.headline().keyword().map(oldText::text);
      Optional<String> newState = after.headline().keyword().map(newText::text);
      if (!oldState.equals(newState)) {
        facts.add(new EntryFact.State(oldState, newState));
      }
      Optional<String> oldPriority =
          before.headline().priority().map(oldText::text).map(EntryComparison::inside);
      Optional<String> newPriority =
          after.headline().priority().map(newText::text).map(EntryComparison::inside);
      if (!oldPriority.equals(newPriority)) {
        facts.add(new EntryFact.Priority(oldPriority, newPriority));
      }
      tags(facts, before.headline().tagNames(oldText), after.headline().tagNames(newText));
      for (PlanningKeyword which : PlanningKeyword.values()) {
        Optional<String> from = date(oldText, before, which);
        Optional<String> to = date(newText, after, which);
        if (!from.equals(to)) {
          facts.add(new EntryFact.Planned(which, from, to));
        }
      }
      properties(
          facts,
          properties(oldText, before.propertyDrawer()),
          properties(newText, after.propertyDrawer()));
      if (!isSameTitle(earlier.title(old), later.title(now))) {
        facts.add(new EntryFact.Title(earlier.title(old), later.title(now)));
      }
    }
    if (!moved && shift != 0 && shift != (moves.hasSameParent(now) ? shiftOfParent(old, now) : 0)) {
      facts.add(new EntryFact.Level(before.level(), after.level()));
    }
    if (moved) {
      facts.add(new EntryFact.Moved(earlier.pathAbove(old), later.pathAbove(now)));
    }
    if (!same) {
      text(
          facts,
          BodyText.of(oldText, before.section()),
          BodyText.of(newText, after.section()),
          shift != 0);
    }
    return facts;
  }

  private int shiftOfParent(int old, int now) {
    return later.level(later.parent(now)) - earlier.level(earlier.parent(old));
  }

  /** A cookie that appears or goes is a change; one that counts otherwise is not. */
  private static boolean isSameTitle(String from, String to) {
    return from.equals(to) || Side.withoutCounts(from).equals(Side.withoutCounts(to));
  }

  private static String inside(String cookie) {
    return cookie.substring(2, cookie.length() - 1);
  }

  private static void tags(List<EntryFact> facts, List<String> before, List<String> after) {
    Set<String> added = new LinkedHashSet<>(after);
    before.forEach(added::remove);
    Set<String> removed = new LinkedHashSet<>(before);
    after.forEach(removed::remove);
    if (!added.isEmpty() || !removed.isEmpty()) {
      facts.add(new EntryFact.Tags(List.copyOf(added), List.copyOf(removed)));
    }
  }

  private static Optional<String> date(SourceText source, Entry entry, PlanningKeyword which) {
    return entry
        .planning()
        .flatMap(line -> line.pair(which))
        .flatMap(pair -> pair.timestamp())
        .map(stamp -> source.text(stamp.span()));
  }

  /** A line of a drawer. */
  private record Line(String name, String value) {}

  private static List<Line> properties(SourceText source, Optional<PropertyDrawer> drawer) {
    return drawer.map(PropertyDrawer::properties).orElse(List.of()).stream()
        .filter(property -> property.key().isPresent())
        .map(property -> line(source, property))
        .toList();
  }

  private static Line line(SourceText source, NodeProperty property) {
    return new Line(
        source.text(property.key().orElseThrow()),
        property.value().map(source::text).map(String::strip).orElse(""));
  }

  /** The first line with a name is compared with the first one of the other side, and so on. */
  private static void properties(List<EntryFact> facts, List<Line> before, List<Line> after) {
    record Values(String name, List<String> old, List<String> now) {}

    if (before.equals(after)) {
      return;
    }
    Map<String, Values> all = new LinkedHashMap<>();
    for (List<Line> side : List.of(before, after)) {
      for (Line line : side) {
        Values values =
            all.computeIfAbsent(
                Settings.propertyKey(line.name()),
                _ -> new Values(line.name(), new ArrayList<>(), new ArrayList<>()));
        (side == before ? values.old() : values.now()).add(line.value());
      }
    }
    for (Values values : all.values()) {
      for (int i = 0; i < Math.max(values.old().size(), values.now().size()); i++) {
        Optional<String> from = values.old().stream().skip(i).findFirst();
        Optional<String> to = values.now().stream().skip(i).findFirst();
        if (!from.equals(to)) {
          facts.add(new EntryFact.Property(values.name(), from, to));
        }
      }
    }
  }

  private static void text(
      List<EntryFact> facts, BodyText before, BodyText after, boolean shifted) {
    if (!joined(before.log(), shifted).equals(joined(after.log(), shifted))) {
      facts.add(new EntryFact.Log());
    }
    SourceText old = SourceText.of(joined(before.lines(), shifted));
    SourceText now = SourceText.of(joined(after.lines(), shifted));
    if (!old.equals(now)) {
      facts.add(new EntryFact.Body(WordDiff.between(old, now).passages()));
    }
  }

  /** Joins lines without the blank ones after the last: they are the space before what follows. */
  private static String joined(List<String> lines, boolean shifted) {
    int end = lines.size();
    while (end > 0 && lines.get(end - 1).isBlank()) {
      end--;
    }
    StringBuilder text = new StringBuilder();
    lines
        .subList(0, end)
        .forEach(line -> text.append(shifted ? line.stripLeading() : line).append('\n'));
    return text.toString();
  }
}
