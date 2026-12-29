package orgami.orgcore.tree;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * The comparable summary of a document used by the write gate (plan/SAFETY.md §4).
 *
 * <p>It holds copies of strings and hashes, no span: the digest of an entry does not change when
 * text is inserted before the entry. Two documents with the same text and the same syntax settings
 * have equal digests, and two documents with equal digests have the same text.
 *
 * @param zerothSection what precedes the first headline, also when there is nothing
 * @param entries every entry at any depth, in text order; {@code level} gives the nesting
 */
public record StructureDigest(Body zerothSection, List<EntryDigest> entries) {
  public StructureDigest {
    entries = List.copyOf(entries);
  }

  /** What an entry says in its headline and planning line, and its body. */
  public record EntryDigest(
      int level,
      Optional<String> keyword,
      Optional<String> priority,
      boolean commented,
      String title,
      List<String> tags,
      List<Planning> planning,
      Body body) {
    public EntryDigest {
      tags = List.copyOf(tags);
      planning = List.copyOf(planning);
    }

    @Override
    public String toString() {
      return "EntryDigest[level=" + level + ", body=" + body + "]";
    }
  }

  /**
   * A planning pair, with its timestamp as written. A change of the letter case of its word is a
   * change of structure, as the agenda then sees it or no longer does.
   */
  public record Planning(PlanningKeyword keyword, boolean inCapitals, String timestamp) {
    @Override
    public String toString() {
      return "Planning[keyword=" + keyword + ", inCapitals=" + inCapitals + "]";
    }
  }

  /** A line of a property drawer, as written. */
  public record Property(String key, String value) {
    @Override
    public String toString() {
      return "Property[]";
    }
  }

  /**
   * The structure of a text without its child entries.
   *
   * @param properties the properties of the property drawer
   * @param drawers names of the other drawers, at any depth, in text order
   * @param textHash SHA-256 of the text, headline and planning line included, child entries
   *     excluded
   */
  public record Body(List<Property> properties, List<String> drawers, String textHash) {
    public Body {
      properties = List.copyOf(properties);
      drawers = List.copyOf(drawers);
    }

    @Override
    public String toString() {
      return "Body[properties="
          + properties.size()
          + ", drawers="
          + drawers.size()
          + ", textHash="
          + textHash
          + "]";
    }
  }

  public static StructureDigest of(Document document) {
    SourceText source = document.source();
    List<Entry> entries = document.allEntries();
    int zerothEnd = entries.isEmpty() ? source.length() : entries.getFirst().span().start();
    List<Node> zerothParts = document.zerothSection().<List<Node>>map(List::of).orElse(List.of());
    return new StructureDigest(
        body(source, zerothParts, new Span(0, zerothEnd)),
        entries.stream().map(entry -> entry(source, entry)).toList());
  }

  private static EntryDigest entry(SourceText source, Entry entry) {
    HeadlineLine headline = entry.headline();
    List<Node> parts = new ArrayList<>(2);
    entry.propertyDrawer().ifPresent(parts::add);
    entry.section().ifPresent(parts::add);
    return new EntryDigest(
        headline.level(),
        headline.keyword().map(source::text),
        headline.priority().map(source::text),
        headline.commented(),
        headline.title().map(source::text).orElse(""),
        headline.tagNames(source),
        entry.planning().map(line -> planning(source, line)).orElse(List.of()),
        body(source, parts, entry.ownSpan()));
  }

  private static List<Planning> planning(SourceText source, PlanningLine line) {
    return line.pairs().stream()
        .map(pair ->
            new Planning(
                pair.keyword(),
                pair.inCapitals(),
                pair.timestamp().map(stamp -> source.text(stamp.span())).orElse("")))
        .toList();
  }

  private static Body body(SourceText source, List<Node> parts, Span ownSpan) {
    List<Property> properties = new ArrayList<>();
    List<String> drawers = new ArrayList<>();
    for (Node part : parts) {
      Trees.walk(
          part,
          node -> {
            if (node instanceof NodeProperty property) {
              properties.add(
                  new Property(
                      property.key().map(source::text).orElse(""),
                      property.value().map(source::text).orElse("")));
            } else if (node instanceof Drawer drawer) {
              drawers.add(drawer.name().map(source::text).orElse(""));
            }
            return true;
          });
    }
    return new Body(properties, drawers, hash(source, ownSpan));
  }

  /** Hashes the UTF-16 units: encoding to UTF-8 would merge texts with unpaired surrogates. */
  private static String hash(SourceText source, Span span) {
    byte[] units = new byte[2 * span.length()];
    for (int i = 0; i < span.length(); i++) {
      char c = source.charAt(span.start() + i);
      units[2 * i] = (byte) (c >> 8);
      units[2 * i + 1] = (byte) c;
    }
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(units));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java platform has SHA-256", e);
    }
  }

  /** Describes the size only: a digest holds file content. */
  @Override
  public String toString() {
    return "StructureDigest[entries=" + entries.size() + "]";
  }
}
