package orgami.engine.settings;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;

/**
 * A line {@code #+PROPERTY: key value}, which gives a property to a whole file.
 *
 * @param key the name in upper case, without the {@code +} of a line that adds to the value
 * @param appended whether the line adds to the value of those before it
 * @param place where the value is
 */
public record PropertyLine(String key, boolean appended, String value, Span place) {
  /** Returns these lines of a document, wherever they are, in text order. */
  public static List<PropertyLine> all(Document document) {
    return all(document.source(), new KeywordLines(document));
  }

  static List<PropertyLine> all(SourceText source, KeywordLines lines) {
    return lines.spans("PROPERTY").stream().flatMap(line -> read(source, line).stream()).toList();
  }

  /** Reads what follows {@code #+PROPERTY:}; nothing if there is no value. */
  private static Optional<PropertyLine> read(SourceText source, Span line) {
    int keyEnd = line.start();
    while (keyEnd < line.end() && !OrgCharacters.isWhitespace(source.charAt(keyEnd))) {
      keyEnd++;
    }
    int valueStart = keyEnd;
    while (valueStart < line.end() && OrgCharacters.isBlank(source.charAt(valueStart))) {
      valueStart++;
    }
    if (keyEnd == line.start() || valueStart == keyEnd) {
      return Optional.empty();
    }
    boolean appended = keyEnd > line.start() + 1 && source.charAt(keyEnd - 1) == '+';
    Span key = new Span(line.start(), appended ? keyEnd - 1 : keyEnd);
    Span value = new Span(valueStart, line.end());
    return Optional.of(
        new PropertyLine(
            Settings.propertyKey(source.text(key)), appended, source.text(value), value));
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PropertyLine[place=" + place + "]";
  }
}
