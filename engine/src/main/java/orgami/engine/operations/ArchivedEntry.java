package orgami.engine.operations;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.index.WrittenPath;
import orgami.engine.preferences.ArchivePreferences;
import orgami.engine.preferences.ArchivePreferences.Context;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * An entry with those it contains, taken out of its file to be archived, with what it had from its
 * place there.
 *
 * @param original the text as it is in the file
 * @param text the same with {@code \n} line endings
 * @param syntax how it is read in its file
 * @param sourceFile the file, absolute
 * @param context the values of the properties to add, but for the time
 * @param done the keyword that marks it done
 * @param isDone whether its own keyword does so
 * @param closed the date of {@code CLOSED}; empty also if {@link #closedIsUnusual}
 */
record ArchivedEntry(
    String original,
    String text,
    SyntaxSettings syntax,
    Path sourceFile,
    Map<Context, String> context,
    List<String> ownTags,
    List<String> inheritedTags,
    Optional<String> done,
    boolean isDone,
    Optional<LocalDate> closed,
    boolean closedIsUnusual) {
  /** {@code org-link-bracket-re}. */
  private static final Pattern LINK =
      Pattern.compile(
          "\\[\\[((?:[^\\[\\]\\\\]|\\\\(?:\\\\\\\\)*[\\[\\]]|\\\\+[^\\[\\]])+)\\](?:\\[(.+?)\\])?\\]");

  private static final Pattern FILLED_COOKIE = Pattern.compile("\\[[0-9]+(?:%|/[0-9]+)\\]");
  private static final Pattern REPEATER = Pattern.compile("[-0-9: \\p{L}.]\\+[0-9]+[hdwmy]");
  private static final String PREFIX = "ARCHIVE_";

  /**
   * The entry as it goes to its new place.
   *
   * @param lines without line endings
   * @param entries their structure there
   */
  record Written(List<String> lines, List<EntryOutline> entries) {
    Written {
      lines = List.copyOf(lines);
      entries = List.copyOf(entries);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Written[lines=" + lines.size() + "]";
    }
  }

  ArchivedEntry {
    context = Map.copyOf(context);
    ownTags = List.copyOf(ownTags);
    inheritedTags = List.copyOf(inheritedTags);
  }

  static ArchivedEntry of(OrgFile file, int index, Path home) {
    Document document = file.document();
    SourceText source = document.source();
    EntryInfo entry = FileOutline.of(file).entries().get(index);
    String original = source.text(SubtreeRemoval.span(document, index));
    String text =
        source.lineEndings().style() == LineEndings.Style.CRLF
            ? original.replace("\r\n", "\n")
            : original;
    Map<Context, String> context = new EnumMap<>(Context.class);
    context.put(Context.FILE, abbreviated(file.path(), home));
    context.put(Context.OLPATH, outlinePath(entry));
    context.put(
        Context.OLID,
        entry
            .parent()
            .flatMap(parent -> parent.ownProperty("ID"))
            .map(PropertyValue::text)
            .orElse(""));
    context.put(Context.CATEGORY, entry.category());
    context.put(Context.TODO, entry.keyword().orElse(""));
    context.put(Context.ITAGS, String.join(" ", entry.inheritedTags()));
    context.put(Context.LTAGS, String.join(" ", entry.ownTags()));
    List<PlanningPair> closings =
        entry.entry().planning().map(line -> line.pairs()).orElse(List.of()).stream()
            .filter(pair -> pair.keyword() == PlanningKeyword.CLOSED)
            .toList();
    Optional<LocalDate> closed = closings.stream().findFirst().flatMap(ArchivedEntry::date);
    List<String> done = file.settings().keywords().done();
    return new ArchivedEntry(
        original,
        text,
        file.settings().syntax(),
        file.path(),
        context,
        entry.ownTags(),
        entry.inheritedTags(),
        done.stream().findFirst(),
        entry.keyword().filter(file.settings().keywords()::isDone).isPresent(),
        closed,
        closings.size() > (closed.isPresent() ? 1 : 0));
  }

  private static Optional<LocalDate> date(PlanningPair closing) {
    return closing
        .timestamp()
        .filter(_ -> closing.inCapitals())
        .filter(stamp -> !stamp.value().active())
        .map(stamp -> stamp.value() instanceof DateStamp one ? one : null)
        .flatMap(stamp -> stamp.date().toLocalDate());
  }

  /** Returns a path as {@code abbreviate-file-name} does. */
  private static String abbreviated(Path file, Path home) {
    return file.startsWith(home) && !file.equals(home)
        ? "~/" + WrittenPath.of(home.relativize(file))
        : WrittenPath.of(file);
  }

  /** Oracle {@code archive-olpath-*}. */
  private static String outlinePath(EntryInfo entry) {
    List<String> titles = new ArrayList<>();
    for (Optional<EntryInfo> above = entry.parent();
        above.isPresent();
        above = above.get().parent()) {
      titles.addFirst(title(above.get()));
    }
    return String.join("/", titles).strip();
  }

  /** Returns a title as {@code org-get-outline-path} gives it. */
  private static String title(EntryInfo entry) {
    SourceText source = entry.file().document().source();
    HeadlineLine line = entry.entry().headline();
    int start =
        line.priorityIsFirst()
            ? line.priority().orElseThrow().end()
            : line.keyword()
                .map(Span::end)
                .orElse(Headline.place(source, entry.entry()).start() + line.level());
    int end = line.tags().map(Span::start).orElse(Headline.place(source, entry.entry()).end());
    String text = FILLED_COOKIE.matcher(source.text(new Span(start, end))).replaceAll("");
    String shown =
        LINK.matcher(text)
            .replaceAll(link ->
                java.util.regex.Matcher.quoteReplacement(
                    link.group(2) == null ? link.group(1) : link.group(2)))
            .strip();
    return line.commented() ? shown.replaceFirst("^COMMENT[ \\t]*", "") : shown;
  }

  /**
   * Writes the entry for its new place, or refuses.
   *
   * @param plan where a refusal goes, at the place of the entry in the file of the plan if it is
   *     there
   * @param offset that place, or 0
   * @param level the number of stars that it gets
   * @param there how the file that receives it is read
   * @param sameFile whether that is its own file
   * @param rules what is written besides the text
   */
  Optional<Written> written(
      PlanBuilder plan,
      int offset,
      int level,
      SyntaxSettings there,
      boolean sameFile,
      ArchivePreferences rules,
      Preferences preferences,
      LocalDateTime now) {
    if (text.indexOf('\r') >= 0) {
      plan.refuse(Refusal.CARRIAGE_RETURN, offset);
      return Optional.empty();
    }
    Stamps stamps = new Stamps(preferences.format());
    if (!stamps.canWriteDayNames()) {
      plan.refuse(Refusal.DAY_NAMES_MISSING, offset);
      return Optional.empty();
    }
    SourceText source = SourceText.of(text.endsWith("\n") ? text : text + "\n");
    List<String> lines = new ArrayList<>(Arrays.asList(source.text().split("\n", -1)));
    lines.removeLast();
    // The entry is read here as in its file, and in the archive as there (archive-local-keywords).
    Document read = OrgParser.parse(source, there);
    List<Entry> entries = read.allEntries();
    List<EntryOutline> outlines = new ArrayList<>(DocumentOutline.of(read).entries());
    int shift = level - entries.getFirst().level();
    if (shift != 0
        && preferences.format().adaptIndentation()
        && lines.stream().anyMatch(line -> !line.isBlank() && !line.startsWith("*"))) {
      plan.refuse(Refusal.INDENTED_TEXT, offset);
      return Optional.empty();
    }
    int column = preferences.tags().column();
    for (int i = 0; i < entries.size(); i++) {
      Headline line = Headline.of(source, entries.get(i), syntax);
      for (int step = 0; step != shift; step += Integer.signum(shift)) {
        // Emacs moves the tags after each star (oracle archive-tags-of-children).
        int stars = line.line().level();
        line = line.changed(0, stars, "*".repeat(stars + Integer.signum(shift))).aligned(column);
      }
      EntryOutline outline = outlines.get(i).withLevel(outlines.get(i).level() + shift);
      if (i == 0) {
        if (writesTags(sameFile, rules)) {
          List<String> tags = Stream.concat(inheritedTags.stream(), ownTags.stream()).toList();
          line = line.withTags(tags).aligned(column);
          outline = outline.withTags(tags);
        }
        if (rules.markDone() && !isDone) {
          if (REPEATER.matcher(text).find()) {
            plan.refuse(Refusal.REPEATING_ENTRY, offset);
            return Optional.empty();
          }
          if (done.isEmpty() || !syntax.equals(there)) {
            plan.refuse(Refusal.ARCHIVE_OTHER_KEYWORDS, offset);
            return Optional.empty();
          }
          line = line.withKeyword(done).aligned(column);
          outline = outline.withKeyword(done);
        }
      }
      lines.set(source.positionAt(entries.get(i).span().start()).line(), line.text());
      outlines.set(i, outline);
    }
    Document moved = OrgParser.parse(SourceText.of(String.join("\n", lines) + "\n"), there);
    // The gate would stop it; here it is an answer.
    if (!DocumentOutline.of(moved).entries().equals(outlines)) {
      plan.refuse(Refusal.ARCHIVED_TEXT_READ_DIFFERENTLY, offset);
      return Optional.empty();
    }
    PlanBuilder additions = new PlanBuilder(moved);
    PropertyDrawer drawer =
        PropertyDrawer.ofEntry(
            additions,
            0,
            new Metadata(additions, 0, preferences.format().adaptIndentation()),
            preferences.format());
    properties(rules.context(), stamps, now)
        .forEach(property -> drawer.set(property.key(), property.value()));
    drawer.write();
    return switch (additions.build()) {
      case Outcome.Planned(EditPlan added) -> {
        SourceText result = added.apply(moved.source()).text();
        outlines.set(
            0,
            outlines
                .getFirst()
                .withBody(outlines.getFirst().body().withProperties(drawer.properties())));
        if (!DocumentOutline.of(OrgParser.parse(result, there)).entries().equals(outlines)) {
          plan.refuse(Refusal.ARCHIVED_TEXT_READ_DIFFERENTLY, offset);
          yield Optional.empty();
        }
        List<String> all = Arrays.asList(result.text().split("\n", -1));
        yield Optional.of(new Written(all.subList(0, all.size() - 1), outlines));
      }
      case Outcome.Refused(Refusal reason, int _) -> {
        plan.refuse(reason, offset);
        yield Optional.empty();
      }
      case Outcome.NoChange _, Outcome.NeedsInput _ -> Optional.of(new Written(lines, outlines));
    };
  }

  private boolean writesTags(boolean sameFile, ArchivePreferences rules) {
    return !inheritedTags.isEmpty()
        && switch (rules.inheritedTags()) {
          case NEVER -> false;
          case IN_SAME_FILE -> sameFile;
          case ALWAYS -> true;
        };
  }

  private List<Property> properties(List<Context> wanted, Stamps stamps, LocalDateTime now) {
    String stamp = stamps.inactive(now).format();
    return wanted.stream()
        .map(one ->
            new Property(
                PREFIX + one,
                one == Context.TIME
                    ? stamp.substring(1, stamp.length() - 1)
                    : context.getOrDefault(one, "")))
        .filter(property -> !property.value().isBlank())
        .toList();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ArchivedEntry[length=" + original.length() + "]";
  }
}
