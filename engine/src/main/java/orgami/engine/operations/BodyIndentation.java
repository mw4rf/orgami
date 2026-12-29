package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.orgcore.tree.Trees;

/**
 * The lines under a headline whose level changes, when they are indented under its title: what
 * {@code org-fixup-indentation} does to them (oracle {@code *-adapt-indentation*}). The number of
 * lines never changes.
 *
 * <ul>
 *   <li>The planning line and the property drawer go under the title, and property lines get the
 *       format of the preferences.
 *   <li>A logbook directly after them moves with the title, if its first line can.
 *   <li>The other lines move together, or stay together if one has not enough blanks to lose.
 *       Footnote definitions and the contents of blocks with the switch {@code -i} stay.
 * </ul>
 *
 * <p>A logbook line without the blanks to lose is refused: Org would delete other characters. So is
 * a carriage return that is a character of its line, and a text that would be read as another one.
 */
final class BodyIndentation {
  private static final Pattern PLANNING =
      Pattern.compile("(?i)[ \\t]*(?:CLOSED|DEADLINE|SCHEDULED):.*");
  private static final Pattern PROPERTY =
      Pattern.compile("([ \\t]*):(\\S+):(?:|[ \\t]+(.*?))[ \\t]*");
  private static final Pattern LOGBOOK = Pattern.compile("(?i)[ \\t]*:LOGBOOK:[ \\t]*");
  private static final Pattern END = Pattern.compile("(?i)[ \\t]*:END:[ \\t]*");

  /** What a line without indentation would become. */
  private static final Pattern STRUCTURE =
      Pattern.compile("(?:\\*+ |\\[fn:[-_\\p{IsAlphabetic}\\p{IsDigit}]+\\]).*");

  private static final Pattern KEEP = Pattern.compile("(?i)-i(?!\\w)");
  private static final Pattern SOURCE_SWITCHES =
      Pattern.compile("(?i)\\S+((?: +(?:-(?:l \".+\"|[ikr])|[-+]n(?: *[0-9]+)?))+)?");

  /** {@code tab-width}, which Org wants to be 8. */
  private static final int TAB = 8;

  private final SourceText source;
  private final FormatPreferences format;
  private final List<Span> places = new ArrayList<>();
  private final List<String> lines = new ArrayList<>();

  /** The lines that never move, as offsets of the file. */
  private final List<Span> still;

  /** The number of lines of the property drawer. */
  private final int propertyLines;

  private int refusedLine = -1;
  private Refusal reason = Refusal.UNUSUAL_INDENTATION;

  BodyIndentation(Document document, Entry entry, FormatPreferences format) {
    this.source = document.source();
    this.format = format;
    int end = entry.ownSpan().end();
    int at = entry.headline().span().end();
    while (at < end) {
      Span place = new Span(at, Lines.contentEnd(source, at));
      places.add(place);
      lines.add(source.text(place));
      at = Lines.end(source, at);
    }
    this.still = entry.section().map(this::stillIn).orElse(List.of());
    this.propertyLines =
        entry
            .propertyDrawer()
            .map(drawer ->
                (int)
                    places.stream()
                        .filter(place -> drawer.span().start() <= place.start())
                        .filter(place -> place.start() < drawer.span().end())
                        .count())
            .orElse(0);
    for (int i = 0; i < lines.size(); i++) {
      if (source.text().startsWith("\r", places.get(i).end())
          && document.source().lineEndings().style() == LineEndings.Style.MIXED) {
        // The carriage return is a character of the line: it is not blank for Org.
        refusedLine = i;
      }
    }
  }

  private List<Span> stillIn(Section section) {
    return Stream.concat(
            Trees.all(section, FootnoteDefinition.class).stream().map(FootnoteDefinition::span),
            Trees.all(section, Block.class).stream()
                .filter(this::keepsIndentation)
                .map(Block::contents))
        .toList();
  }

  /**
   * {@code org-src-preserve-indentation-p}: a switch comes directly after the language of a source
   * block, and anywhere on the first line of an example (oracle {@code
   * demote-subtree-adapt-indentation-block-switches}).
   */
  private boolean keepsIndentation(Block block) {
    String parameters = block.parameters().map(source::text).orElse("");
    return switch (block.name().map(source::text).orElse("").toLowerCase(Locale.ROOT)) {
      case "example" -> KEEP.matcher(parameters).find();
      case "src" -> {
        Matcher switches = SOURCE_SWITCHES.matcher(parameters);
        yield switches.lookingAt()
            && switches.group(1) != null
            && KEEP.matcher(switches.group(1)).find();
      }
      default -> false;
    };
  }

  /**
   * Follows the headline by one command.
   *
   * @param difference how many stars are added; negative if some are removed
   * @param level the new one
   */
  void shift(int difference, int level) {
    int at = 0;
    if (!lines.isEmpty() && PLANNING.matcher(lines.getFirst()).matches()) {
      indent(at++, level + 1);
    }
    for (int end = at + propertyLines; at < end; at++) {
      formatProperty(at);
      indent(at, level + 1);
    }
    int text = shiftLogbook(at, difference);
    if (difference < 0 && !canLose(text, -difference)) {
      return;
    }
    for (int i = text; i < lines.size(); i++) {
      if (moves(i)) {
        indent(i, indentation(i) + difference);
      }
    }
  }

  /** Returns the line after the logbook, or its first line if there is none or it stays. */
  private int shiftLogbook(int start, int difference) {
    if (start >= lines.size() || !LOGBOOK.matcher(lines.get(start)).matches()) {
      return start;
    }
    int end = start + 1;
    while (end < lines.size() && !END.matcher(lines.get(end)).matches()) {
      end++;
    }
    if (end == lines.size() || indentation(start) + difference < 0) {
      return start;
    }
    for (int i = start; i <= end; i++) {
      String line = lines.get(i);
      if (difference > 0) {
        // Blank lines too: Org does not look at them.
        lines.set(i, " ".repeat(difference) + line);
      } else if (line.startsWith(" ".repeat(-difference))) {
        lines.set(i, line.substring(-difference));
      } else {
        refuse(i);
      }
    }
    return end + 1;
  }

  private boolean canLose(int start, int columns) {
    for (int i = start; i < lines.size(); i++) {
      if (moves(i)) {
        int own = indentation(i);
        if (own < columns
            || own == columns && STRUCTURE.matcher(lines.get(i).stripLeading()).matches()) {
          return false;
        }
      }
    }
    return true;
  }

  private boolean moves(int line) {
    int start = places.get(line).start();
    return blanks(line) < lines.get(line).length()
        && still.stream().noneMatch(span -> span.start() <= start && start < span.end());
  }

  /** {@code org--align-node-property}. The indentation is not its matter. */
  private void formatProperty(int line) {
    Matcher property = PROPERTY.matcher(lines.get(line));
    String word = lines.get(line).strip();
    if (!property.matches() || word.equalsIgnoreCase(":PROPERTIES:") || isEnd(line)) {
      return;
    }
    String value = property.group(3) == null ? "" : property.group(3);
    Optional<String> text = PropertyDrawer.line(new Property(property.group(2), value), format);
    if (text.isPresent()) {
      lines.set(line, property.group(1) + text.get());
    } else if (refusedLine < 0) {
      refusedLine = line;
      reason = Refusal.PROPERTY_READ_DIFFERENTLY;
    }
  }

  private boolean isEnd(int line) {
    return END.matcher(lines.get(line)).matches();
  }

  /**
   * {@code indent-line-to}: what is there already stays as far as it can, and what is new has tabs
   * from the first tab stop on (oracle {@code *-adapt-indentation-tabs}).
   */
  private void indent(int line, int column) {
    int old = indentation(line);
    if (old == column) {
      return;
    }
    String text = lines.get(line);
    String kept = text.substring(0, blanks(line));
    if (old > column) {
      while (DisplayWidth.column(kept) > column) {
        kept = kept.substring(0, kept.length() - 1);
      }
    } else if (column / TAB > old / TAB) {
      while (kept.endsWith(" ")) {
        kept = kept.substring(0, kept.length() - 1);
      }
      int from = DisplayWidth.column(kept);
      kept += "\t".repeat(column / TAB - from / TAB);
    }
    lines.set(
        line, kept + " ".repeat(column - DisplayWidth.column(kept)) + text.substring(blanks(line)));
  }

  private int indentation(int line) {
    return DisplayWidth.column(lines.get(line).substring(0, blanks(line)));
  }

  private int blanks(int line) {
    String text = lines.get(line);
    int at = 0;
    while (at < text.length() && OrgCharacters.isBlank(text.charAt(at))) {
      at++;
    }
    return at;
  }

  private void refuse(int line) {
    refusedLine = refusedLine < 0 ? line : refusedLine;
  }

  /** Gives the lines that have changed to a plan. */
  void write(PlanBuilder plan, int entry) {
    if (refusedLine >= 0) {
      plan.refuse(reason, places.get(refusedLine).start());
    }
    for (int i = 0; i < lines.size(); i++) {
      plan.withinLine(entry, places.get(i), lines.get(i));
    }
    if (!isReadAs(plan.outline(entry).body())) {
      plan.refuse(Refusal.UNUSUAL_INDENTATION, places.getFirst().start());
    }
  }

  /**
   * Returns whether the lines still have their structure. A star before a tab is text at the start
   * of a line only: indented, it starts a list item, which takes lines below it.
   */
  private boolean isReadAs(BodyOutline body) {
    if (lines.isEmpty()) {
      return true;
    }
    String text = "* \n" + String.join("\n", lines) + "\n";
    List<EntryOutline> entries =
        DocumentOutline.of(OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS)).entries();
    return entries.size() == 1 && entries.getFirst().body().equals(body);
  }
}
