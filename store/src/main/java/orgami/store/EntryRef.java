package orgami.store;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.StructureDigest;
import orgami.store.GateTarget.Reference;
import orgami.store.GateTarget.Reference.ByContent;
import orgami.store.GateTarget.Reference.ById;

/**
 * Designates an entry of a file from one moment to another (plan/SAFETY.md §5). Captured when the
 * user acts, and resolved against the file as it is when it is written: never by position.
 *
 * <p>It holds text of the file, a title or an identifier: {@link #encode} is not for a log.
 *
 * @param reference the form that the {@link Gate} checks. The gate finds the entry again by its own
 *     means, on purpose: a mistake here is refused there.
 */
public record EntryRef(Reference reference) {
  /** What became of the entry. */
  public sealed interface Resolution {
    /**
     * The entry is there, and no other can be meant.
     *
     * @param entry its place in {@code Document.allEntries}, from 0
     */
    record Found(int entry) implements Resolution {}

    /** No entry can be meant with certainty. */
    enum Failure implements Resolution {
      /** No entry has this identifier or this path. */
      NOT_FOUND,
      /** Several entries of the file have this identifier. */
      DUPLICATE_ID,
      /** Several entries have this path, because entries above them have the same title. */
      AMBIGUOUS_PATH,
      /** The entry of this path, which has no identifier, does not have the text it had. */
      CONTENT_CHANGED
    }
  }

  private static final String ID = "ID";
  private static final String BY_ID = "id:";
  private static final Pattern BY_PATH =
      Pattern.compile("path:([0-9]{1,9}):([0-9a-f]{64}):(.*)", Pattern.DOTALL);
  private static final Pattern ESCAPED = Pattern.compile("%([0-9a-f]{4})");

  public EntryRef {
    Objects.requireNonNull(reference);
  }

  /**
   * Captures an entry: by its identifier, or by its path and content if it has none or shares it
   * with another entry of the file.
   *
   * @param entry its place in {@code Document.allEntries}, from 0
   * @throws IndexOutOfBoundsException if there is no such entry
   */
  public static EntryRef capture(Document document, int entry) {
    List<EntryOutline> entries = DocumentOutline.of(document).entries();
    return id(entries.get(entry))
        .filter(id -> holders(entries, id).size() == 1)
        .map(id -> new EntryRef(new ById(id)))
        .orElseGet(() -> captureByContent(document, entry));
  }

  /** Captures an entry by its path and content, for a change that removes its identifier. */
  public static EntryRef captureByContent(Document document, int entry) {
    List<EntryOutline> entries = DocumentOutline.of(document).entries();
    String hash = StructureDigest.of(document).entries().get(entry).body().textHash();
    return new EntryRef(new ByContent(path(entries, entry), ordinal(entries, entry), hash));
  }

  /**
   * Captures every entry of a document, each as {@link #capture} does, in the order of {@code
   * Document.allEntries}. The document is summarised once and not once for each entry.
   */
  public static List<EntryRef> captureAll(Document document) {
    List<StructureDigest.EntryDigest> entries = StructureDigest.of(document).entries();
    Map<String, Integer> holders = new HashMap<>();
    for (StructureDigest.EntryDigest entry : entries) {
      identifiers(entry).distinct().forEach(id -> holders.merge(id, 1, Integer::sum));
    }
    List<EntryRef> references = new ArrayList<>(entries.size());
    // The entries that contain the next one or its siblings, the outermost first.
    Deque<Ancestor> open = new ArrayDeque<>();
    open.addLast(new Ancestor(0, List.of(), new HashMap<>()));
    for (StructureDigest.EntryDigest entry : entries) {
      while (open.size() > 1 && open.getLast().level() >= entry.level()) {
        open.removeLast();
      }
      Ancestor parent = open.getLast();
      int ordinal = parent.titles().merge(entry.title(), 1, Integer::sum) - 1;
      List<String> path = new ArrayList<>(parent.path());
      path.add(entry.title());
      open.addLast(new Ancestor(entry.level(), path, new HashMap<>()));
      references.add(
          identifiers(entry)
              .findFirst()
              .filter(id -> holders.get(id) == 1)
              .map(id -> new EntryRef(new ById(id)))
              .orElseGet(
                  () -> new EntryRef(new ByContent(path, ordinal, entry.body().textHash()))));
    }
    return references;
  }

  /**
   * @param titles how many children had each title so far
   */
  private record Ancestor(int level, List<String> path, Map<String, Integer> titles) {}

  private static Stream<String> identifiers(StructureDigest.EntryDigest entry) {
    return entry.body().properties().stream()
        .filter(property -> property.key().equalsIgnoreCase(ID) && !property.value().isBlank())
        .map(StructureDigest.Property::value);
  }

  /** Finds the entry in a document, which may be newer than the one it was captured in. */
  public Resolution resolve(Document document) {
    List<EntryOutline> entries = DocumentOutline.of(document).entries();
    return switch (reference) {
      case ById(String id) -> only(holders(entries, id), Resolution.Failure.DUPLICATE_ID);
      case ByContent(List<String> path, int ordinal, String hash) -> {
        List<Integer> candidates =
            IntStream.range(0, entries.size())
                .filter(i -> entries.get(i).title().equals(path.getLast()))
                .filter(i -> path(entries, i).equals(path) && ordinal(entries, i) == ordinal)
                .boxed()
                .toList();
        Resolution found = only(candidates, Resolution.Failure.AMBIGUOUS_PATH);
        yield found instanceof Resolution.Found(int entry)
                && !StructureDigest.of(document).entries().get(entry).body().textHash().equals(hash)
            ? Resolution.Failure.CONTENT_CHANGED
            : found;
      }
    };
  }

  private static Resolution only(List<Integer> candidates, Resolution.Failure several) {
    return switch (candidates.size()) {
      case 0 -> Resolution.Failure.NOT_FOUND;
      case 1 -> new Resolution.Found(candidates.getFirst());
      default -> several;
    };
  }

  /** An identifier without text identifies nothing. */
  private static Optional<String> id(EntryOutline entry) {
    return entry.body().properties().stream()
        .filter(property -> property.key().equalsIgnoreCase(ID) && !property.value().isBlank())
        .map(StructureDigest.Property::value)
        .findFirst();
  }

  private static List<Integer> holders(List<EntryOutline> entries, String id) {
    return IntStream.range(0, entries.size())
        .filter(i ->
            entries.get(i).body().properties().stream()
                .anyMatch(
                    property -> property.key().equalsIgnoreCase(ID) && property.value().equals(id)))
        .boxed()
        .toList();
  }

  /** Returns the entry that contains another one, or -1. */
  private static int parent(List<EntryOutline> entries, int entry) {
    int parent = entry - 1;
    while (parent >= 0 && entries.get(parent).level() >= entries.get(entry).level()) {
      parent--;
    }
    return parent;
  }

  private static List<String> path(List<EntryOutline> entries, int entry) {
    LinkedList<String> titles = new LinkedList<>();
    for (int one = entry; one >= 0; one = parent(entries, one)) {
      titles.addFirst(entries.get(one).title());
    }
    return titles;
  }

  private static int ordinal(List<EntryOutline> entries, int entry) {
    int parent = parent(entries, entry);
    return (int)
        IntStream.range(parent + 1, entry)
            .filter(i -> entries.get(i).title().equals(entries.get(entry).title()))
            .filter(i -> parent(entries, i) == parent)
            .count();
  }

  /**
   * Returns a text on one line, without white space, that {@link #parse} reads back: {@code
   * id:<identifier>}, or {@code path:<ordinal>:<hash>:<title>/<title>}. In identifiers and titles,
   * {@code %} and four hexadecimal digits stand for a slash, a percent sign, white space and
   * control characters.
   */
  public String encode() {
    return switch (reference) {
      case ById(String id) -> BY_ID + escape(id);
      case ByContent(List<String> path, int ordinal, String hash) ->
          "path:"
              + ordinal
              + ":"
              + hash
              + ":"
              + String.join("/", path.stream().map(EntryRef::escape).toList());
    };
  }

  /** Reads what {@link #encode} gives; empty if the text is not of that form. */
  public static Optional<EntryRef> parse(String text) {
    if (text.startsWith(BY_ID)) {
      return unescape(text.substring(BY_ID.length()))
          .filter(id -> !id.isBlank())
          .map(id -> new EntryRef(new ById(id)));
    }
    Matcher byPath = BY_PATH.matcher(text);
    if (!byPath.matches()) {
      return Optional.empty();
    }
    List<Optional<String>> titles =
        Arrays.stream(byPath.group(3).split("/", -1)).map(EntryRef::unescape).toList();
    if (titles.stream().anyMatch(Optional::isEmpty)) {
      return Optional.empty();
    }
    List<String> path = new ArrayList<>(titles.stream().map(Optional::get).toList());
    return Optional.of(
        new EntryRef(new ByContent(path, Integer.parseInt(byPath.group(1)), byPath.group(2))));
  }

  private static boolean isPlain(char c) {
    return c != '%'
        && c != '/'
        && !Character.isWhitespace(c)
        && !Character.isSpaceChar(c)
        && !Character.isISOControl(c);
  }

  private static String escape(String text) {
    StringBuilder result = new StringBuilder();
    for (char c : text.toCharArray()) {
      if (isPlain(c)) {
        result.append(c);
      } else {
        result.append(String.format(Locale.ROOT, "%%%04x", (int) c));
      }
    }
    return result.toString();
  }

  private static Optional<String> unescape(String text) {
    StringBuilder result = new StringBuilder();
    Matcher escaped = ESCAPED.matcher(text);
    int at = 0;
    while (at < text.length()) {
      if (isPlain(text.charAt(at))) {
        result.append(text.charAt(at++));
      } else if (escaped.region(at, text.length()).lookingAt()) {
        result.append((char) Integer.parseInt(escaped.group(1), 16));
        at = escaped.end();
      } else {
        return Optional.empty();
      }
    }
    return Optional.of(result.toString());
  }
}
