package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.orgcore.tree.ZerothSection;

/**
 * The property drawer of an entry or of the file, which this class creates, changes and removes as
 * {@code org-entry-put} and {@code org-entry-delete} do.
 *
 * <p>Take one drawer per holder and plan, call {@link #set} and {@link #delete} as often as needed,
 * then {@link #write} once: nothing reaches the plan before, neither edits nor structure. Each call
 * sees the result of those before it.
 *
 * <p>A new drawer goes to the same offset as a new planning line above it and a new logbook below
 * it, and insertions at one offset keep the order of the calls: so {@link Metadata} first, then
 * this class, then {@link Logbook}.
 *
 * <p>The texts are not judged here: {@link SetProperty} has the rules on names, types and
 * identifiers. Here a line is only refused if it would not be read back as the property meant.
 */
final class PropertyDrawer {
  /** The parts of {@code format.property_format}: a doubled per cent sign, or a text. */
  private static final Pattern DIRECTIVE = Pattern.compile("%(?:(%)|(-?)([1-9][0-9]{0,2})?s)");

  private static final String OPENING = ":PROPERTIES:";
  private static final String CLOSING = ":END:";
  private static final String NIL = "nil";

  /**
   * A line of the drawer.
   *
   * @param old the line of the file that it was
   * @param written the new text; nothing for a line that stays as it is
   */
  private record Line(
      Optional<NodeProperty> old, Property property, int column, Optional<String> written) {}

  private final PlanBuilder plan;
  private final SourceText source;
  private final Scope scope;
  private final Optional<orgami.orgcore.tree.PropertyDrawer> existing;

  /** Where a new drawer goes. */
  private final int place;

  private final int newColumn;
  private final FormatPreferences format;

  private final List<Line> lines = new ArrayList<>();

  /** Whether the drawer of the file is still there. */
  private boolean kept;

  private PropertyDrawer(
      PlanBuilder plan,
      Scope scope,
      Optional<orgami.orgcore.tree.PropertyDrawer> existing,
      int place,
      int newColumn,
      FormatPreferences format) {
    this.plan = plan;
    this.source = plan.document().source();
    this.scope = scope;
    this.existing = existing;
    this.place = place;
    this.newColumn = newColumn;
    this.format = format;
    this.kept = existing.isPresent();
    for (NodeProperty line :
        existing.map(orgami.orgcore.tree.PropertyDrawer::properties).orElse(List.of())) {
      lines.add(
          new Line(
              Optional.of(line),
              new Property(text(line.key()), text(line.value())),
              Lines.indentation(source, line.span().start()),
              Optional.empty()));
    }
  }

  /**
   * Returns the drawer of an entry. A drawer that is not directly after the headline and the
   * planning line is an ordinary one, and a new one goes above it (oracle {@code
   * property-hostile-*}).
   *
   * @param metadata that of the entry in this plan, after any change of the planning line
   */
  static PropertyDrawer ofEntry(
      PlanBuilder plan, int entry, Metadata metadata, FormatPreferences format) {
    return new PropertyDrawer(
        plan,
        new Scope.EntryText(entry),
        plan.document().allEntries().get(entry).propertyDrawer(),
        metadata.planningEnd(),
        metadata.indentation(),
        format);
  }

  /**
   * Returns the drawer of the file, which is at its top or below the comments there (oracle {@code
   * property-file-level*}); a file without any text gets one (oracle {@code
   * property-file-level-empty-file}). The plan is refused if the file starts with a headline, where
   * the commands of Emacs act on the first entry (oracle {@code
   * property-file-level-headline-first}); or if the drawer that Org reads is not where its commands
   * look for it, after a blank line, where they would add a second one (oracle {@code
   * property-file-level-blank-before-drawer}).
   */
  static PropertyDrawer ofFile(PlanBuilder plan, FormatPreferences format) {
    Optional<ZerothSection> section = plan.document().zerothSection();
    if (section.isEmpty()) {
      int start = 0;
      if (plan.document().allEntries().isEmpty()) {
        // Nothing, or a byte order mark alone.
        start = plan.document().source().length();
      } else {
        plan.refuse(Refusal.NO_TEXT_BEFORE_HEADLINES, 0);
      }
      return new PropertyDrawer(
          plan, Scope.Place.ZEROTH_SECTION, Optional.empty(), start, 0, format);
    }
    SourceText source = plan.document().source();
    int place = section.get().span().start();
    Optional<Element> comment =
        section.get().elements().stream().findFirst().filter(Comment.class::isInstance);
    if (comment.isPresent()) {
      place = comment.get().span().end();
      if (Lines.indentation(source, comment.get().span().start()) > 0) {
        // The drawer would take an indentation that no case shows.
        plan.refuse(Refusal.UNUSUAL_PROPERTY_DRAWER, comment.get().span().start());
      }
    }
    Optional<orgami.orgcore.tree.PropertyDrawer> drawer = section.get().propertyDrawer();
    if (drawer.isPresent() && drawer.get().span().start() != place) {
      plan.refuse(Refusal.UNUSUAL_PROPERTY_DRAWER, drawer.get().span().start());
    }
    return new PropertyDrawer(plan, Scope.Place.ZEROTH_SECTION, drawer, place, 0, format);
  }

  /**
   * Returns the lines of a drawer for an entry that is not in the file yet, without line endings;
   * none if there is no property. Nothing if a property would not be read back.
   *
   * @param column the indentation, as {@link Metadata#indentation} gives it for an entry
   */
  static Optional<List<String>> newLines(
      List<Property> properties, int column, FormatPreferences format) {
    List<String> texts = new ArrayList<>();
    for (Property property : properties) {
      Optional<String> text = line(property, format);
      if (text.isEmpty()) {
        return Optional.empty();
      }
      texts.add(text.get());
    }
    return Optional.of(texts.isEmpty() ? List.of() : enclosed(texts, column));
  }

  /** Returns the properties as the calls so far leave them. */
  List<Property> properties() {
    return lines.stream().map(Line::property).toList();
  }

  /**
   * Returns the value of a property in this drawer as {@code org-entry-get} gives it: that of the
   * last line {@code :KEY:}, then those of the lines {@code :KEY+:}. The value {@code nil} is none.
   *
   * @param name without the {@code +} of a line that adds to a value
   */
  Optional<String> value(String name) {
    Optional<String> base =
        properties().stream()
            .filter(property -> isSameKey(property.key(), name))
            .reduce((_, last) -> last)
            .map(Property::value)
            .filter(value -> !value.equals(NIL));
    List<String> parts =
        Stream.concat(
                base.stream(),
                properties().stream()
                    .filter(property -> isSameKey(property.key(), name + "+"))
                    .map(Property::value))
            .toList();
    return parts.isEmpty()
        ? Optional.empty()
        : Optional.of(String.join(" ", parts)).filter(value -> !value.equals(NIL));
  }

  /**
   * Writes a value. The first line that has the key is written again in its place, with the key as
   * given here and in the format of the preferences (oracle {@code property-replace*}); without
   * one, a new line goes last (oracle {@code property-append*}), in a new drawer if there is none.
   * The line has the indentation of the property above it, the first one that of the drawer (oracle
   * {@code property-append-indented-like-previous}, {@code
   * property-replace-indented-like-previous}).
   *
   * @param key as written, with the {@code +} of a line that adds to a value; letter case does not
   *     matter to find the line
   * @param value one line; the blanks around it are left out
   */
  void set(String key, String value) {
    Property property = new Property(key, trimmed(value));
    Optional<String> text = line(property, format);
    if (text.isEmpty()) {
      plan.refuse(Refusal.PROPERTY_READ_DIFFERENTLY, offset());
      return;
    }
    int at = 0;
    while (at < lines.size() && !isSameKey(lines.get(at).property().key(), key)) {
      at++;
    }
    int column = at == 0 ? column() : lines.get(at - 1).column();
    if (at == lines.size()) {
      lines.add(new Line(Optional.empty(), property, column, text));
    } else {
      lines.set(at, new Line(lines.get(at).old(), property, column, text));
    }
  }

  /**
   * Removes the lines of a property, those that add to it and the duplicates included (oracle
   * {@code property-delete-plus-lines}). A drawer that is empty then goes away, also if it was
   * before (oracle {@code property-delete-last}, {@code property-delete-absent-empty-drawer}).
   *
   * @param key letter case does not matter
   */
  void delete(String key) {
    lines.removeIf(line ->
        isSameKey(line.property().key(), key) || isSameKey(line.property().key(), key + "+"));
    if (lines.isEmpty()) {
      kept = false;
    }
  }

  /** Puts the changes into the plan, edits and structure. */
  void write() {
    if (plan.isRefused()) {
      return;
    }
    List<Property> properties = properties();
    outline(body -> body.withProperties(properties));
    if (kept) {
      rewrite();
      return;
    }
    if (existing.isPresent()) {
      Span drawer = existing.get().span();
      if (lines.isEmpty()) {
        refuseWhatWouldTakeItsPlace(drawer);
      }
      delete(drawer);
    }
    if (!lines.isEmpty()) {
      List<String> texts = lines.stream().map(line -> line.written().orElseThrow()).toList();
      insert(place, enclosed(texts, newColumn));
    }
  }

  private void rewrite() {
    for (NodeProperty old : existing.orElseThrow().properties()) {
      Optional<Line> now =
          lines.stream()
              .filter(line -> line.old().filter(one -> one == old).isPresent())
              .findFirst();
      if (now.isEmpty()) {
        delete(old.span());
      } else if (now.get().written().isPresent()) {
        replace(old.span(), Metadata.margin(now.get().column()) + now.get().written().get());
      }
    }
    insert(
        existing.orElseThrow().contents().end(),
        lines.stream()
            .filter(line -> line.old().isEmpty())
            .map(line -> Metadata.margin(line.column()) + line.written().orElseThrow())
            .toList());
  }

  private void replace(Span line, String text) {
    int end = source.lineContentEnd(source.positionAt(line.start()).line());
    Span content = new Span(line.start(), Lines.contentEnd(source, line.start()));
    if (source.text(content).equals(text)) {
      return;
    }
    if (content.end() < end) {
      // The carriage return is a character of the old value, which goes away (mixed line endings).
      plan.refuse(Refusal.CARRIAGE_RETURN, content.end());
      return;
    }
    if (scope instanceof Scope.EntryText(int entry)) {
      plan.withinLine(entry, content, text);
    } else {
      delete(line);
      insert(line.start(), List.of(text));
    }
  }

  private void delete(Span span) {
    plan.deleteLines(scope, span);
  }

  private void insert(int offset, List<String> texts) {
    plan.insertLines(scope, offset, texts);
  }

  private void outline(UnaryOperator<BodyOutline> change) {
    if (scope instanceof Scope.EntryText(int entry)) {
      plan.outline(entry, outline -> outline.withBody(change.apply(outline.body())));
    } else {
      plan.zerothOutline(change);
    }
  }

  /**
   * Without the drawer, the line below it can be read as a planning line or as the start of another
   * property drawer (oracle {@code property-delete-last-before-*}): refuses then.
   */
  private void refuseWhatWouldTakeItsPlace(Span drawer) {
    Document document = plan.document();
    boolean inEntry = scope instanceof Scope.EntryText;
    Span own =
        scope instanceof Scope.EntryText(int entry)
            ? document.allEntries().get(entry).ownSpan()
            : document.zerothSection().orElseThrow().span();
    Document rest =
        OrgParser.parse(
            SourceText.of(
                source.text(new Span(own.start(), drawer.start()))
                    + source.text(new Span(drawer.end(), own.end()))),
            SyntaxSettings.DEFAULTS);
    if (!inEntry) {
      if (rest.zerothSection().flatMap(ZerothSection::propertyDrawer).isPresent()) {
        plan.refuse(Refusal.TEXT_BECOMES_PROPERTIES, drawer.end());
      }
      return;
    }
    Entry entry = rest.allEntries().getFirst();
    if (entry.propertyDrawer().isPresent()) {
      plan.refuse(Refusal.TEXT_BECOMES_PROPERTIES, drawer.end());
    }
    if (entry.planning().isPresent() && !hasPlanning()) {
      plan.refuse(Refusal.TEXT_BECOMES_PLANNING, drawer.end());
    }
  }

  private boolean hasPlanning() {
    return scope instanceof Scope.EntryText(int entry)
        && plan.document().allEntries().get(entry).planning().isPresent();
  }

  private int column() {
    return kept ? Lines.indentation(source, existing.orElseThrow().span().start()) : newColumn;
  }

  private int offset() {
    return existing.map(drawer -> drawer.span().start()).orElse(place);
  }

  private String text(Optional<Span> span) {
    return span.map(source::text).orElse("");
  }

  private static List<String> enclosed(List<String> texts, int column) {
    return Stream.of(Stream.of(OPENING), texts.stream(), Stream.of(CLOSING))
        .flatMap(part -> part)
        .map(text -> Metadata.margin(column) + text)
        .collect(Collectors.toUnmodifiableList());
  }

  /**
   * Returns a line in the format of the preferences, without indentation: {@code org-trim} removes
   * the blanks at its ends (oracle {@code property-empty-value}, {@code
   * property-format-aligned-right}). Nothing if it is not read as this property.
   */
  static Optional<String> line(Property property, FormatPreferences format) {
    return formatted(property, format.propertyFormat())
        .map(PropertyDrawer::trimmed)
        .filter(text -> isReadAs(text, property));
  }

  private static Optional<String> formatted(Property property, String format) {
    StringBuilder text = new StringBuilder();
    List<String> values = List.of(":" + property.key() + ":", property.value());
    Matcher directives = DIRECTIVE.matcher(format);
    int used = 0;
    int at = 0;
    while (directives.find()) {
      text.append(format, at, directives.start());
      at = directives.end();
      if (directives.group(1) != null) {
        text.append('%');
      } else if (used == values.size()) {
        return Optional.empty();
      } else {
        String value = values.get(used++);
        int width = directives.group(3) == null ? 0 : Integer.parseInt(directives.group(3));
        // Columns, not characters (oracle property-format-wide-key).
        String padding = " ".repeat(Math.max(0, width - DisplayWidth.of(value)));
        boolean left = !directives.group(2).isEmpty();
        text.append(left ? value + padding : padding + value);
      }
    }
    text.append(format.substring(at));
    return used == values.size() ? Optional.of(text.toString()) : Optional.empty();
  }

  private static boolean isReadAs(String text, Property property) {
    SourceText probe = SourceText.of("* \n" + OPENING + "\n" + text + "\n" + CLOSING + "\n");
    Document document = OrgParser.parse(probe, SyntaxSettings.DEFAULTS);
    Entry entry = document.allEntries().getFirst();
    return document.allEntries().size() == 1
        && entry.section().isEmpty()
        && entry
            .propertyDrawer()
            .map(orgami.orgcore.tree.PropertyDrawer::properties)
            .filter(found -> found.size() == 1)
            .map(List::getFirst)
            .map(line ->
                new Property(
                    line.key().map(probe::text).orElse(""),
                    line.value().map(probe::text).orElse("")))
            .filter(property::equals)
            .isPresent();
  }

  /**
   * Returns whether two keys are the same for Emacs, which folds case but never makes an ASCII
   * letter equal to another character, such as the Kelvin sign.
   */
  static boolean isSameKey(String one, String other) {
    if (!one.equalsIgnoreCase(other)) {
      return false;
    }
    for (int i = 0; i < one.length(); i++) {
      if (one.charAt(i) < 0x80 != other.charAt(i) < 0x80) {
        return false;
      }
    }
    return true;
  }

  /** Removes the spaces and tabs at both ends, and no other white space. */
  static String trimmed(String text) {
    int start = 0;
    int end = text.length();
    while (start < end && OrgCharacters.isBlank(text.charAt(start))) {
      start++;
    }
    while (end > start && OrgCharacters.isBlank(text.charAt(end - 1))) {
      end--;
    }
    return text.substring(start, end);
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "PropertyDrawer[lines=" + lines.size() + "]";
  }
}
