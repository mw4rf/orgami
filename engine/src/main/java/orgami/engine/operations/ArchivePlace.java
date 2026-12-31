package orgami.engine.operations;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.ArchivedEntry.Written;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * The place in a file where an archived entry goes, as {@code org-archive-subtree} finds or makes
 * it. Finding it puts into the plan what changes around it: blank lines, headlines of a date tree.
 * What is wrong refuses the plan.
 */
final class ArchivePlace {
  private static final String MODE_LINE = "#    -*- mode: org -*-";
  private static final String BYTE_ORDER_MARK = "\uFEFF";
  private static final String TAGS =
      "(?:[ \\t]+:(?:[\\p{IsAlphabetic}\\p{IsDigit}_@#%]+:)+)?[ \\t]*";

  /** What Org looks for in a title at each level of a date tree, anywhere in it. */
  private static final List<Pattern> DATES =
      List.of(
          Pattern.compile("([12][0-9]{3})"),
          Pattern.compile("([12][0-9]{3}-[01][0-9]) \\w+", Pattern.UNICODE_CHARACTER_CLASS),
          Pattern.compile(
              "([12][0-9]{3}-[01][0-9]-[0123][0-9]) \\w+", Pattern.UNICODE_CHARACTER_CLASS));

  private final PlanBuilder plan;
  private final Document document;
  private final SourceText source;
  private final List<Entry> all;
  private final SyntaxSettings syntax;
  private final FormatPreferences format;

  /** The entry that the new ones come before, or the number of entries. */
  private int position;

  /** The headlines made here, and the blank lines around them. */
  private final List<String> lines = new ArrayList<>();

  private final List<EntryOutline> headings = new ArrayList<>();
  private int level = 1;
  private boolean blankAfter;

  private ArchivePlace(PlanBuilder plan, SyntaxSettings syntax, FormatPreferences format) {
    this.plan = plan;
    this.document = plan.document();
    this.source = document.source();
    this.all = document.allEntries();
    this.syntax = syntax;
    this.format = format;
    this.position = all.size();
  }

  /**
   * Finds the place in a file.
   *
   * @param day the date under which the entry goes in a date tree
   * @param header the first lines of a file without text; a file with text does not get them
   */
  static ArchivePlace find(
      PlanBuilder plan,
      SyntaxSettings syntax,
      FormatPreferences format,
      ArchiveLocation location,
      LocalDate day,
      List<String> header,
      boolean reversed) {
    ArchivePlace place = new ArchivePlace(plan, syntax, format);
    boolean bare = !location.dateTree() && location.heading().isEmpty();
    if (!bare && hasOddLevels(place.document)) {
      plan.refuse(Refusal.ODD_LEVELS, 0);
    } else if (reversed) {
      place.first(bare, header);
    } else if (place.isEmpty()) {
      place.inNewText(location, day, header);
    } else if (location.dateTree()) {
      place.inDateTree(day, location.heading());
    } else if (bare) {
      place.atEnd();
    } else {
      place.under(location.heading().orElseThrow());
    }
    return place;
  }

  /** Returns the first lines of an archive file without text. */
  static List<String> header(ArchivedEntry entry, String fileName, boolean isNew, boolean from) {
    List<String> lines = new ArrayList<>();
    if (!isOrg(fileName)) {
      lines.addAll(List.of(MODE_LINE, ""));
    }
    if (isNew && from) {
      lines.addAll(
          List.of("", "Archived entries from file " + WrittenPath.of(entry.sourceFile()), ""));
    }
    return lines;
  }

  private static boolean isOrg(String fileName) {
    return fileName.toLowerCase(Locale.ROOT).endsWith(".org");
  }

  private boolean isEmpty() {
    return source.length() == 0 || source.text().equals(BYTE_ORDER_MARK);
  }

  /** Returns whether {@code #+STARTUP: odd} doubles the levels of a file. */
  static boolean hasOddLevels(Document document) {
    DocumentOutline outline = DocumentOutline.of(document);
    return Stream.concat(
            Stream.of(outline.zerothSection()), outline.entries().stream().map(EntryOutline::body))
        .map(BodyOutline::keywords)
        .flatMap(List::stream)
        .filter(line -> line.key().equalsIgnoreCase("STARTUP"))
        .anyMatch(
            line -> List.of(line.value().toLowerCase(Locale.ROOT).split("\\s+")).contains("odd"));
  }

  /** Returns the number of stars that the entry gets there. */
  int level() {
    return level;
  }

  /** Returns the entry that the new ones come before, or the number of entries. */
  int position() {
    return position;
  }

  /** Returns how many entries come there with the headlines made here. */
  int added(Written entry) {
    return headings.size() + entry.entries().size();
  }

  /** Puts the entry there. */
  void add(Written entry) {
    List<String> text = new ArrayList<>(lines);
    text.addAll(entry.lines());
    if (blankAfter) {
      text.add("");
    }
    List<EntryOutline> outlines = new ArrayList<>(headings);
    outlines.addAll(entry.entries());
    plan.addEntries(position, text, outlines);
  }

  /**
   * Oracle {@code archive-reversed*}: before the first entry, or after the text of a file without
   * entry, and without blank line.
   */
  private void first(boolean bare, List<String> header) {
    position = 0;
    if (!bare) {
      plan.refuse(Refusal.ARCHIVE_NEWEST_FIRST, 0);
    } else if (isEmpty() && !header.isEmpty()) {
      plan.insertLines(Scope.Place.ZEROTH_SECTION, source.length(), header);
    }
  }

  private void inNewText(ArchiveLocation location, LocalDate day, List<String> header) {
    List<String> before = new ArrayList<>(header);
    if (location.dateTree()) {
      while (!before.isEmpty() && before.getLast().isEmpty()) {
        before.removeLast();
      }
      // Oracle archive-location-datetree-new; without any text, capture-new-file-datetree.
      if (before.isEmpty()) {
        before.add("");
      }
      if (format.blankBeforeNewEntry() == FormatPreferences.BlankBeforeEntry.ALWAYS) {
        before.add("");
      }
      plan.insertLines(Scope.Place.ZEROTH_SECTION, source.length(), before);
      makeDays(day, 0);
      location.heading().ifPresent(heading -> make(heading));
    } else {
      before.add("");
      plan.insertLines(Scope.Place.ZEROTH_SECTION, source.length(), before);
      location
          .heading()
          .ifPresent(heading -> {
            make(heading);
            lines.add("");
          });
    }
  }

  /**
   * Oracle {@code archive-existing-file*}: one more blank line, or only the end of the last line.
   */
  private void atEnd() {
    if (source.text().endsWith("\n")) {
      plan.insertLines(before(), source.length(), List.of(""));
    }
  }

  /** Oracle {@code archive-location-heading-*}. */
  private void under(String heading) {
    int found = find(heading, 0, all.size());
    if (found < 0) {
      plan.insertLines(before(), source.length(), List.of(""));
      make(heading);
      lines.add("");
    } else {
      level = all.get(found).level() + 1;
      position = OutlinePaths.subtreeEnd(all, found);
      space(1);
    }
  }

  /**
   * Returns the entry whose headline is a text, tags aside, whatever the letter case (oracle {@code
   * archive-location-heading-similar}, {@code archive-location-heading-other-case}); -1 for none.
   */
  private int find(String heading, int from, int to) {
    Pattern line =
        Pattern.compile(
            Pattern.quote(heading) + TAGS, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    for (int i = from; i < to; i++) {
      if (line.matcher(source.text(Headline.place(source, all.get(i)))).matches()) {
        return i;
      }
    }
    return -1;
  }

  /** Oracle {@code archive-location-datetree-*}. */
  private void inDateTree(LocalDate day, Optional<String> heading) {
    if (DocumentOutline.of(document).entries().stream()
        .flatMap(entry -> entry.body().properties().stream())
        .anyMatch(property -> property.key().equalsIgnoreCase("DATE_TREE"))) {
      plan.refuse(Refusal.UNUSUAL_DATE_TREE, 0);
      return;
    }
    int from = 0;
    int to = all.size();
    for (int depth = 0; depth < DATES.size(); depth++) {
      int found = date(depth, title(day, depth), from, to);
      if (plan.isRefused()) {
        return;
      }
      boolean exists = found >= 0 && key(depth, found).equals(key(depth, title(day, depth)));
      if (!exists) {
        position = found < 0 ? to : found;
        Span region =
            new Span(
                depth == 0 ? 0 : all.get(from).span().start(),
                to == all.size() ? source.length() : all.get(to).span().start());
        space(blankBeforeHeadline(region) ? 1 : 0);
        blankAfter = position < all.size();
        makeDays(day, depth);
        heading.ifPresent(this::make);
        return;
      }
      from = found;
      to = OutlinePaths.subtreeEnd(all, found);
    }
    underDay(from, to, heading);
  }

  private void underDay(int day, int end, Optional<String> heading) {
    int found = heading.map(text -> find(text, day, end)).orElse(-1);
    if (found >= 0) {
      level = all.get(found).level() + 1;
      position = OutlinePaths.subtreeEnd(all, found);
      space(0);
      blankAfter = position == end && end < all.size();
      return;
    }
    level = all.get(day).level() + 1;
    position = end;
    blankAfter = end < all.size();
    if (blankAfter) {
      // Emacs does not see the last newline of the day: what is empty after it stays after it.
      Span own = all.get(end - 1).ownSpan();
      int last = source.lineStart(source.positionAt(own.end() - 1).line());
      if (last > own.start() && emptyLine(last) > 0) {
        plan.deleteLines(end - 1, new Span(last, own.end()));
      }
    }
    heading.ifPresent(this::make);
  }

  /** Returns the length of a line that has only its ending, or 0 for another one. */
  private int emptyLine(int start) {
    boolean mixed = source.lineEndings().style() == LineEndings.Style.MIXED;
    int content = source.lineContentEnd(source.positionAt(start).line());
    return content == start || !mixed && Lines.contentEnd(source, start) == start
        ? Lines.end(source, start) - start
        : 0;
  }

  /** Returns the first entry of a level of the tree that has a date, or a later one; -1 if none. */
  private int date(int depth, String title, int from, int to) {
    for (int i = from; i < to; i++) {
      if (all.get(i).level() == depth + 1) {
        String text = all.get(i).headline().title().map(source::text).orElse("");
        Matcher date = DATES.get(depth).matcher(text);
        if (date.find()) {
          if (date.start() > 0 || depth == 0 && !date.group().equals(text)) {
            // Org takes any headline with these digits for a part of the tree.
            plan.refuse(Refusal.UNUSUAL_DATE_TREE, all.get(i).span().start());
            return -1;
          }
          if (date.group(1).compareTo(key(depth, title)) >= 0) {
            return i;
          }
        }
      }
    }
    return -1;
  }

  private String key(int depth, int entry) {
    return key(depth, all.get(entry).headline().title().map(source::text).orElse(""));
  }

  private static String key(int depth, String title) {
    Matcher date = DATES.get(depth).matcher(title);
    return date.find() ? date.group(1) : "";
  }

  private static String title(LocalDate day, int depth) {
    return DateTree.titles(day, Locale.ENGLISH).get(depth);
  }

  /** Makes the headlines of a day from a level on. */
  private void makeDays(LocalDate day, int from) {
    boolean english = format.dayNames().getLanguage().equals(Locale.ENGLISH.getLanguage());
    if (!english || day.getYear() < 1000 || day.getYear() > 2999) {
      plan.refuse(Refusal.UNUSUAL_DATE_TREE, 0);
      return;
    }
    for (int depth = from; depth < DATES.size(); depth++) {
      if (depth > from
          && format.blankBeforeNewEntry() == FormatPreferences.BlankBeforeEntry.ALWAYS) {
        lines.add("");
      }
      make("*".repeat(depth + 1) + " " + title(day, depth));
    }
  }

  private void make(String headline) {
    List<EntryOutline> read =
        DocumentOutline.of(OrgParser.parse(SourceText.of(headline + "\n"), syntax)).entries();
    if (read.size() != 1 || read.getFirst().title().isEmpty()) {
      plan.refuse(Refusal.ARCHIVE_LOCATION_INVALID, 0);
      return;
    }
    lines.add(headline);
    headings.add(read.getFirst());
    level = read.getFirst().level() + 1;
  }

  /** Returns what has the text before the place. */
  private Scope before() {
    return position == 0 ? Scope.Place.ZEROTH_SECTION : new Scope.EntryText(position - 1);
  }

  private int offset() {
    return position < all.size() ? all.get(position).span().start() : source.length();
  }

  /** Returns the start of the text before the place, after a byte order mark. */
  private int startBefore() {
    int start = position == 0 ? 0 : all.get(position - 1).span().start();
    return start == 0 && source.text().startsWith(BYTE_ORDER_MARK) ? 1 : start;
  }

  /** Returns the end of the text before the place, without the white space there. */
  private int contentEnd() {
    int start = startBefore();
    int end = offset();
    while (end > start && " \t\r\n".indexOf(source.charAt(end - 1)) >= 0) {
      end--;
    }
    return end;
  }

  /**
   * Leaves a number of blank lines before the place, and no white space at the end of the line
   * above them (oracle {@code archive-location-heading-blanks}).
   */
  private void space(int wanted) {
    int end = contentEnd();
    int blanks = startBefore();
    int count = wanted + 1;
    if (end > startBefore()) {
      count = wanted;
      blanks = Lines.end(source, end - 1);
      int line = Lines.contentEnd(source, end - 1);
      if (position > 0
          && end
              <= Headline.place(source, all.get(position - 1)).start()
                  + all.get(position - 1).level()) {
        // Emacs removes the space after the stars, and the line is no headline any more.
        plan.refuse(Refusal.EMPTY_HEADLINE_BEFORE, all.get(position - 1).span().start());
        return;
      }
      if (source.lineEndings().style() == LineEndings.Style.MIXED
          && line < source.length()
          && source.charAt(line) == '\r') {
        plan.refuse(Refusal.CARRIAGE_RETURN, line);
        return;
      }
      if (end < line) {
        if (position == 0) {
          plan.refuse(Refusal.ARCHIVE_PLACE, end);
          return;
        }
        plan.trimEnd(position - 1, new Span(end, line), syntax);
      }
    }
    int kept = blanks;
    while (count > 0 && kept < offset() && emptyLine(kept) > 0) {
      kept += emptyLine(kept);
      count--;
    }
    if (count > 0) {
      kept = blanks;
      count = end > startBefore() ? wanted : wanted + 1;
    }
    if (kept < offset()) {
      plan.deleteLines(before(), new Span(kept, offset()));
    }
    if (count > 0) {
      plan.insertLines(before(), offset(), java.util.Collections.nCopies(count, ""));
    }
  }

  /**
   * Returns whether Emacs puts a blank line before a headline of a date tree: {@code
   * org--blank-before-heading-p}, called when the white space before the place is gone.
   *
   * @param region what Emacs sees: the tree, or the part of it in which the headline goes
   */
  private boolean blankBeforeHeadline(Span region) {
    if (format.blankBeforeNewEntry() != FormatPreferences.BlankBeforeEntry.AUTO) {
      return format.blankBeforeNewEntry() == FormatPreferences.BlankBeforeEntry.ALWAYS;
    }
    int start = Math.max(region.start(), source.text().startsWith(BYTE_ORDER_MARK) ? 1 : 0);
    String above = unified(new Span(start, Math.max(start, contentEnd())));
    String text = above + unified(new Span(offset(), Math.max(offset(), region.end())));
    List<Integer> headlines = new ArrayList<>();
    Matcher stars = Pattern.compile("(?m)^\\*+ ").matcher(text);
    while (stars.find()) {
      headlines.add(stars.start());
    }
    List<Integer> before = headlines.stream().filter(at -> at <= above.length()).toList();
    if (headlines.isEmpty()) {
      return false;
    }
    int headline = before.isEmpty() ? headlines.getFirst() : before.getLast();
    if (headline > 0) {
      return isAfterEmptyLine(text, headline);
    }
    if (headlines.size() > 1) {
      return isAfterEmptyLine(text, headlines.get(1));
    }
    int end = text.length();
    while (end > 0 && " \t".indexOf(text.charAt(end - 1)) >= 0) {
      end--;
    }
    return end > 0 && text.charAt(end - 1) == '\n' && isAfterEmptyLine(text, end);
  }

  private String unified(Span span) {
    return source.text(span).replace("\r\n", "\n");
  }

  private static boolean isAfterEmptyLine(String text, int lineStart) {
    int start = text.lastIndexOf('\n', lineStart - 2) + 1;
    return text.substring(start, lineStart).isBlank();
  }
}
