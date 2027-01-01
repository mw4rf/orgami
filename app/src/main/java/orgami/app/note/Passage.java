package orgami.app.note;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import orgami.app.editor.org.Properties;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.AttachmentFolder.Holder;
import orgami.engine.operations.ReplaceBody;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.ZerothSection;
import orgami.store.EntryRef;
import orgami.store.EntryRef.Resolution.Found;
import orgami.store.GateTarget.Reference;
import orgami.store.WriteRequest;

/**
 * A part of a file that is open in the editor, as it was read: the text of an entry with or without
 * its child entries, what is before the first headline, or the whole file. Immutable.
 */
public final class Passage {
  private static final int NO_ENTRY = -1;

  private final FileOutline outline;
  private final int entry;
  private final Extent extent;
  private final String text;

  private Passage(FileOutline outline, int entry, Extent extent) {
    this.outline = outline;
    this.entry = entry;
    this.extent = extent;
    this.text = source().text(ReplaceBody.span(outline.file(), entry, extent));
  }

  /** The text of an entry, without its headline, its planning, its properties and its log. */
  public static Passage section(SelectedEntry entry) {
    return new Passage(FileOutline.of(entry.file()), entry.index(), Extent.SECTION);
  }

  /** The same with the child entries. */
  public static Passage subtree(SelectedEntry entry) {
    return new Passage(FileOutline.of(entry.file()), entry.index(), Extent.SUBTREE);
  }

  public static Passage beforeFirstHeadline(FileOutline outline) {
    return new Passage(outline, NO_ENTRY, Extent.BEFORE_FIRST_HEADLINE);
  }

  public static Passage wholeFile(FileOutline outline) {
    return new Passage(outline, NO_ENTRY, Extent.WHOLE_FILE);
  }

  /** The empty text of a file that is not there, for what is typed before it is. */
  public static Passage ofNothing(Path file, Preferences preferences) {
    return wholeFile(FileOutline.of(new SettingsReader(preferences).read(file, SourceText.of(""))));
  }

  public Path path() {
    return file().path();
  }

  public OrgFile file() {
    return outline.file();
  }

  public Extent extent() {
    return extent;
  }

  /** The entry that the text belongs to; nothing if it belongs to the file. */
  public Optional<EntryInfo> entry() {
    return entry == NO_ENTRY ? Optional.empty() : Optional.of(outline.entries().get(entry));
  }

  /** The entries whose headlines are in the text, in order. */
  List<EntryInfo> entries() {
    List<EntryInfo> all = outline.entries();
    return switch (extent) {
      case SECTION, BEFORE_FIRST_HEADLINE -> List.of();
      case WHOLE_FILE -> all;
      case SUBTREE -> {
        int end = entry + 1;
        while (end < all.size() && all.get(end).entry().level() > all.get(entry).entry().level()) {
          end++;
        }
        yield all.subList(entry + 1, end);
      }
    };
  }

  private SourceText source() {
    return file().document().source();
  }

  /**
   * Returns what says where the attachments of an entry of the text are.
   *
   * @param properties what the text says of it: see {@code LineImage.properties}
   */
  public Holder holder(String properties) {
    SourceText text = SourceText.of(above() + properties);
    FileOutline holders =
        FileOutline.of(
            new OrgFile(path(), OrgParser.parse(text, SyntaxSettings.DEFAULTS), file().settings()));
    return holders.entries().isEmpty()
        ? Holder.of(holders)
        : Holder.of(holders.entries().getLast());
  }

  /** The same for the entry that the text belongs to and for those that contain it. */
  private String above() {
    StringBuilder above = new StringBuilder();
    if (entry != NO_ENTRY) {
      Document document = file().document();
      Properties.add(
          above,
          0,
          document.zerothSection().flatMap(ZerothSection::propertyDrawer).map(document::text));
      Deque<EntryInfo> entries = new ArrayDeque<>();
      for (Optional<EntryInfo> at = entry(); at.isPresent(); at = at.get().parent()) {
        entries.push(at.get());
      }
      for (EntryInfo one : entries) {
        Properties.add(
            above, one.entry().level(), one.entry().propertyDrawer().map(document::text));
      }
    }
    return above.toString();
  }

  /** The text exactly as it is in the file, line endings included. */
  public String text() {
    return text;
  }

  /** Returns where a place of the text is in the file. */
  public int offsetInFile(int offset) {
    return ReplaceBody.span(outline.file(), entry, extent).start() + offset;
  }

  /** Returns where a place of the file is in the text, or the nearest one. */
  public int offsetOf(int offsetInFile) {
    int start = ReplaceBody.span(file(), entry, extent).start();
    return Math.clamp((long) offsetInFile - start, 0, text.length());
  }

  /** Returns how many lines of the file are before the text. */
  public int linesBefore() {
    int start = ReplaceBody.span(file(), entry, extent).start();
    String before = source().text().substring(0, start);
    // The last headline of a file may have no line break: the text begins below it.
    boolean below = !before.isEmpty() && !before.endsWith("\n") && !before.equals("\uFEFF");
    return (int) before.chars().filter(c -> c == '\n').count() + (below ? 1 : 0);
  }

  /** What ends the lines that are added. */
  String newLine() {
    return source().lineEndings().style() == LineEndings.Style.CRLF ? "\r\n" : "\n";
  }

  /**
   * What the commands of the structure read besides the text: the file around it, as it was read.
   *
   * @param before the file up to {@code head}
   * @param head the headline of an entry that is edited with its child entries, with its planning
   *     line and its drawers: a part of the entry that the editor does not show. Empty for another
   *     extent
   * @param after the file after the text
   */
  record Surroundings(String before, String head, String after) {
    /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Surroundings[" + before.length() + ", " + head.length() + ", " + after.length() + "]";
    }
  }

  Surroundings surroundings() {
    String all = source().text();
    Span place = ReplaceBody.span(file(), entry, extent);
    String after = all.substring(place.end());
    return switch (extent) {
      // Nothing is before them but a byte order mark, which is no line.
      case WHOLE_FILE, BEFORE_FIRST_HEADLINE -> new Surroundings("", "", after);
      case SECTION -> new Surroundings(all.substring(0, place.start()), "", after);
      case SUBTREE -> {
        int start = entry().orElseThrow().entry().span().start();
        String head = all.substring(start, place.start());
        // The last headline of a file may have no line break: the text begins below it.
        String end = head.endsWith("\n") ? "" : newLine();
        yield new Surroundings(all.substring(0, start), head + end, after);
      }
    };
  }

  /** The change that puts another text in its place. */
  ReplaceBody replacement(String after) {
    return new ReplaceBody(extent, ReplaceBody.body(file(), entry, extent), after);
  }

  /** Returns the file as it would be with another text in its place. */
  public OrgFile with(String typed, Preferences preferences) {
    String all = source().text();
    Span place = ReplaceBody.span(file(), entry, extent);
    String before = all.substring(0, place.start());
    String after = all.substring(place.end());
    // The headline of the last entry may have no line break, nor what is typed.
    boolean first = typed.isEmpty() || before.isEmpty() || before.endsWith("\n");
    boolean last = typed.isEmpty() || after.isEmpty() || typed.endsWith("\n");
    boolean marked = before.equals("\uFEFF");
    return new SettingsReader(preferences)
        .read(
            path(),
            SourceText.of(
                before
                    + (first || marked ? "" : newLine())
                    + typed
                    + (last ? "" : newLine())
                    + after));
  }

  /** Returns where the text is in the file that {@link #with} makes of it. */
  public int startWith(String typed) {
    String all = source().text();
    int start = offsetInFile(0);
    boolean first =
        typed.isEmpty() || start == 0 || all.charAt(start - 1) == '\n' || all.charAt(0) == '\uFEFF';
    return start + (first ? 0 : newLine().length());
  }

  /** Returns why a text cannot be put in its place, and where the reason is in that text. */
  public Optional<ReplaceBody.Problem> problem(String after, Preferences preferences) {
    // A change of a text has no date.
    return replacement(after)
        .problem(
            new Situation(
                file(),
                entry == NO_ENTRY ? OptionalInt.empty() : OptionalInt.of(entry),
                preferences,
                LocalDateTime.MIN));
  }

  /** Whether another state of the passage is one of the same state of the file. */
  public boolean isOfSameFile(Passage other) {
    return file() == other.file();
  }

  /**
   * Whether this is the text that was typed, as a save writes it: the end of its lines may differ.
   */
  public boolean holds(String typed) {
    return plain(text).equals(plain(typed)) || typed.isEmpty() && text.isBlank();
  }

  private static String plain(String text) {
    String lines = text.replace("\r\n", "\n");
    return lines.isEmpty() || lines.endsWith("\n") ? lines : lines + "\n";
  }

  /** The request to write another text in its place. */
  public WriteRequest request(OperationRequests requests, String after) {
    ReplaceBody operation = replacement(after);
    return entry == NO_ENTRY
        ? requests.onFile(operation, path())
        : requests.onEntry(operation, path(), EntryRef.capture(file().document(), entry));
  }

  // --- The same passage in the file as it is later ---------------------------

  /**
   * Finds the passage in another state of the file. An entry is found by its identifier, or by its
   * path if no other one has the same. If its title or one above it is another, it is found when
   * nothing else in the file has changed. In doubt it is not: what is written there would go to a
   * place that was guessed.
   */
  public Optional<Passage> in(FileOutline now) {
    if (entry == NO_ENTRY || now.file() == file()) {
      return Optional.of(new Passage(now, entry, extent));
    }
    return entryIn(now).map(found -> new Passage(now, found, extent));
  }

  private Optional<Integer> entryIn(FileOutline now) {
    EntryRef sought = EntryRef.capture(file().document(), entry);
    return switch (sought.resolve(now.file().document())) {
      case Found(int found) -> Optional.of(found);
      case EntryRef.Resolution.Failure _ when sought.reference() instanceof Reference.ById ->
          Optional.empty();
      case EntryRef.Resolution.Failure failure ->
          failure == EntryRef.Resolution.Failure.CONTENT_CHANGED
              ? onlyOneOfItsPath(now).or(() -> inTheSamePlace(now))
              : inTheSamePlace(now);
    };
  }

  /**
   * Finds the passage in the file that was just written with another text in its place. If nothing
   * above it has changed, that is where it was, even if the file has another entry of its path.
   */
  public Optional<Passage> inWritten(FileOutline now) {
    if (entry == NO_ENTRY) {
      return in(now);
    }
    int start = ReplaceBody.span(file(), entry, extent).start();
    String written = now.file().document().source().text();
    return entry < now.entries().size()
            && written.startsWith(source().text().substring(0, start))
            && now.entries().get(entry).entry().span().start()
                == entry().orElseThrow().entry().span().start()
        ? Optional.of(new Passage(now, entry, extent))
        : in(now);
  }

  /**
   * Returns the passage in the same file after its entries were given identifiers: each is where it
   * was among them.
   */
  public Passage completed(FileOutline now) {
    return new Passage(now, entry, extent);
  }

  private static List<String> path(EntryRef reference) {
    return reference.reference() instanceof Reference.ByContent(List<String> path, _, _)
        ? path
        : List.of();
  }

  private Optional<Integer> onlyOneOfItsPath(FileOutline now) {
    List<EntryRef> before = EntryRef.captureAll(file().document());
    List<EntryRef> after = EntryRef.captureAll(now.file().document());
    List<String> path = path(before.get(entry));
    List<Integer> found =
        IntStream.range(0, after.size())
            .filter(i -> path(after.get(i)).equals(path))
            .boxed()
            .toList();
    return found.size() == 1 && before.stream().filter(one -> path(one).equals(path)).count() == 1
        ? Optional.of(found.getFirst())
        : Optional.empty();
  }

  /** If one entry at most is not what it was, and this one still has its title or its text. */
  private Optional<Integer> inTheSamePlace(FileOutline now) {
    List<EntryInfo> before = outline.entries();
    List<EntryInfo> after = now.entries();
    if (before.size() != after.size()) {
      return Optional.empty();
    }
    int changed = 0;
    for (int i = 0; i < before.size(); i++) {
      if (before.get(i).entry().level() != after.get(i).entry().level()) {
        return Optional.empty();
      }
      changed += ownText(before.get(i)).equals(ownText(after.get(i))) ? 0 : 1;
    }
    boolean known =
        before.get(entry).title().equals(after.get(entry).title())
            || section(outline, entry).equals(section(now, entry));
    return changed <= 1 && known ? Optional.of(entry) : Optional.empty();
  }

  private static String ownText(EntryInfo entry) {
    return entry.file().document().source().text(entry.entry().ownSpan());
  }

  private static String section(FileOutline outline, int entry) {
    Span span = ReplaceBody.span(outline.file(), entry, Extent.SECTION);
    return outline.file().document().source().text(span);
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Passage[" + path() + ", " + extent + ", length=" + text.length() + "]";
  }
}
