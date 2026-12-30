package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.function.BinaryOperator;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.orgcore.tree.Trees;

/**
 * The lines {@code #+KEY: value} of a file, wherever Org reads one, and a change of their values.
 */
final class SettingLines {
  /**
   * @param part the entry that has the line; empty before the first headline
   * @param place among the lines of that part
   * @param key in capitals
   * @param value without the blanks around it, empty if there is none
   */
  private record Line(OptionalInt part, int place, KeywordLine node, String key, String value) {}

  private final SourceText source;
  private final List<Line> lines = new ArrayList<>();

  SettingLines(Document document) {
    this.source = document.source();
    add(Part.beforeFirstHeadline(document));
    for (int entry = 0; entry < document.allEntries().size(); entry++) {
      add(Part.of(document, entry));
    }
  }

  private void add(Part part) {
    List<KeywordLine> found = new ArrayList<>();
    part.section()
        .ifPresent(section ->
            Trees.walk(
                section,
                node -> {
                  if (node instanceof KeywordLine line) {
                    found.add(line);
                  }
                  return true;
                }));
    for (int place = 0; place < found.size(); place++) {
      KeywordLine line = found.get(place);
      lines.add(
          new Line(
              part.entry(),
              place,
              line,
              line.key().map(source::text).orElse("").toUpperCase(Locale.ROOT),
              line.value().map(source::text).orElse("")));
    }
  }

  /** Returns the values of the lines that have one of some keys, in text order. */
  List<String> values(List<String> keys) {
    return lines.stream().filter(line -> keys.contains(line.key())).map(Line::value).toList();
  }

  /** Returns whether there is a line with one of some keys, whatever its value. */
  boolean has(List<String> keys) {
    return lines.stream().anyMatch(line -> keys.contains(line.key()));
  }

  /**
   * Gives values another content, and states it.
   *
   * @param change receives the key, in capitals, and the value, in text order
   */
  void rewrite(PlanBuilder plan, List<String> keys, BinaryOperator<String> change) {
    for (Line line : lines) {
      if (!keys.contains(line.key())) {
        continue;
      }
      String value = change.apply(line.key(), line.value());
      if (value.equals(line.value())) {
        continue;
      }
      Span old = line.node().value().orElseThrow();
      // Nothing is left after the colon of a line that has lost its value.
      Span place =
          value.isEmpty() ? new Span(line.node().key().orElseThrow().end() + 1, old.end()) : old;
      Scope scope =
          line.part().isPresent()
              ? new Scope.EntryText(line.part().getAsInt())
              : Scope.Place.ZEROTH_SECTION;
      if (line.part().isPresent()) {
        plan.outline(
            line.part().getAsInt(),
            outline -> outline.withBody(withValue(outline.body(), line.place(), value)));
      } else {
        plan.zerothOutline(outline -> withValue(outline, line.place(), value));
      }
      plan.withinLine(scope, place, value);
    }
  }

  private static BodyOutline withValue(BodyOutline body, int place, String value) {
    List<Property> keywords = new ArrayList<>(body.keywords());
    keywords.set(place, new Property(keywords.get(place).key(), value));
    return body.withKeywords(keywords);
  }
}
