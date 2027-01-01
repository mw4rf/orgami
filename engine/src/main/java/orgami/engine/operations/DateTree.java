package orgami.engine.operations;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.NotePeriod;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.ZerothSection;

/**
 * The heading of a day in the date tree of a file, as {@code org-datetree-find-date-create} finds
 * it. What is missing is created by {@link #create}.
 *
 * <p>The years are at the top level of the file, under a heading that is given, or under the one
 * that has the property {@code DATE_TREE}.
 *
 * @param entry the day, or the last heading above it that exists; -1 for none
 * @param missing the headlines to create, from the outermost, without final newline
 * @param before the entry in front of which the first one goes; -1 for the end of the part that
 *     {@code entry} contains, or of the file
 * @param level the number of stars of the day
 */
record DateTree(int entry, List<Heading> missing, int before, int level) {
  private static final String PROPERTY = "DATE_TREE";
  private static final Pattern YEAR = Pattern.compile("([12][0-9]{3})");
  private static final Pattern WEEK = Pattern.compile("([12][0-9]{3}-W[0-5][0-9])");
  private static final Pattern MONTH =
      Pattern.compile("([12][0-9]{3}-[01][0-9]) [\\p{L}\\p{M}\\p{N}]");
  private static final Pattern DAY =
      Pattern.compile("([12][0-9]{3}-[01][0-9]-[0123][0-9]) [\\p{L}\\p{M}\\p{N}]");
  private static final BodyOutline EMPTY =
      new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of());

  /** A heading to create. */
  record Heading(int stars, String title) {
    String text() {
      return "*".repeat(stars) + " " + title;
    }

    EntryOutline outline() {
      return new EntryOutline(
          stars, Optional.empty(), Optional.empty(), false, title, List.of(), List.of(), EMPTY);
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Heading[stars=" + stars + "]";
    }
  }

  /**
   * A level of the tree.
   *
   * @param pattern finds the heading by the number at its start, whatever the names after it
   */
  private record Step(String number, String title, Pattern pattern) {}

  DateTree {
    missing = List.copyOf(missing);
  }

  /**
   * Returns why Org cannot create the tree, or not find it again.
   *
   * @param ofFile whether the tree is not under a heading that is given
   */
  static Optional<Refusal> obstacle(
      Document document, LocalDate day, FormatPreferences format, boolean ofFile) {
    if (ofFile && hasFileProperty(document)) {
      // Emacs fails: there is no heading that has the tree.
      return Optional.of(Refusal.TARGET_NOT_FOUND);
    }
    if (day.getYear() < 1000 || day.getYear() > 2999) {
      // Org does not find such a year again, and would add another tree each time.
      return Optional.of(Refusal.INVALID_DATE);
    }
    return new Stamps(format).canWriteDayNames()
        ? Optional.empty()
        : Optional.of(Refusal.DAY_NAMES_MISSING);
  }

  static boolean hasFileProperty(Document document) {
    SourceText source = document.source();
    return document.zerothSection().flatMap(ZerothSection::propertyDrawer).stream()
        .flatMap(drawer -> drawer.properties().stream())
        .flatMap(line -> line.name(source).stream())
        .anyMatch(name -> PropertyDrawer.isSameKey(source.text(name), PROPERTY));
  }

  /**
   * Finds the day, or the place of what is missing: headings are compared by their numbers, in the
   * order of the text (oracle {@code capture-datetree-*}).
   *
   * @param base the heading that the tree is under; empty for the property or the top level
   */
  static DateTree find(
      Document document,
      HeadingLevels levels,
      Optional<Integer> base,
      LocalDate day,
      Locale language) {
    return find(document, levels, base.orElseGet(() -> holder(document)), steps(day, language));
  }

  /**
   * Finds every day that {@link #find} finds at once, by the number of its heading: such as {@code
   * 2026-12-02}, which may be that of no day.
   *
   * @return the headings, as their places in {@code Document.allEntries}
   */
  static SortedMap<String, Integer> all(Document document) {
    return all(document, holder(document), List.of(YEAR, MONTH, DAY));
  }

  /** Does the same for the weeks, the months or the years. */
  static SortedMap<String, Integer> all(Document document, NotePeriod period) {
    return switch (period) {
      case WEEK -> all(document, -1, List.of(YEAR, WEEK));
      case MONTH -> all(document, holder(document), List.of(YEAR, MONTH));
      case YEAR -> all(document, -1, List.of(YEAR));
    };
  }

  private static SortedMap<String, Integer> all(
      Document document, int holder, List<Pattern> patterns) {
    List<Entry> entries = document.allEntries();
    HeadingLevels levels = HeadingLevels.of(document);
    int level = holder < 0 ? 1 : levels.below(entries.get(holder).level());
    SortedMap<String, Integer> found = new TreeMap<>();
    found.put("", holder);
    for (int i = 0; i < patterns.size(); i++) {
      SortedMap<String, Integer> below = new TreeMap<>();
      for (Map.Entry<String, Integer> above : found.entrySet()) {
        int end =
            above.getValue() < 0
                ? entries.size()
                : OutlinePaths.subtreeEnd(entries, above.getValue());
        // The first heading that is not before the one that is sought ends the search: so what is
        // found is what is after all that was there.
        String last = "";
        for (int at = above.getValue() + 1; at < end; at++) {
          if (entries.get(at).level() == levels.stars(level + i)) {
            Matcher number =
                patterns.get(i).matcher(OutlinePaths.title(document.source(), entries.get(at)));
            if (number.find() && number.group(1).compareTo(last) > 0) {
              last = number.group(1);
              if (last.startsWith(above.getKey())) {
                below.put(last, at);
              }
            }
          }
        }
      }
      found = below;
    }
    return found;
  }

  /** Finds the heading of a week, a month or a year, which has only its year above it. */
  static DateTree find(
      Document document, HeadingLevels levels, NotePeriod period, LocalDate day, Locale language) {
    List<Step> steps = steps(day, language);
    return switch (period) {
      case WEEK -> find(document, levels, -1, week(day));
      case MONTH -> find(document, levels, holder(document), steps.subList(0, 2));
      case YEAR -> find(document, levels, -1, steps.subList(0, 1));
    };
  }

  private static List<Step> week(LocalDate day) {
    int year = day.get(IsoFields.WEEK_BASED_YEAR);
    int number = day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    String week = String.format(Locale.ROOT, "%04d-W%02d", year, number);
    return List.of(year(year), new Step(week, week, WEEK));
  }

  /**
   * @param holder the heading that the tree is under; -1 for the top level
   */
  private static DateTree find(
      Document document, HeadingLevels levels, int holder, List<Step> steps) {
    SourceText source = document.source();
    List<Entry> entries = document.allEntries();
    int above = holder;
    int start = above < 0 ? 0 : above + 1;
    int end = above < 0 ? entries.size() : OutlinePaths.subtreeEnd(entries, above);
    int level = above < 0 ? 1 : levels.below(entries.get(above).level());
    for (int i = 0; i < steps.size(); i++) {
      Step step = steps.get(i);
      int stars = levels.stars(level + i);
      int found = -1;
      boolean same = false;
      for (int at = start; at < end && found < 0; at++) {
        if (entries.get(at).level() == stars) {
          Matcher number = step.pattern().matcher(OutlinePaths.title(source, entries.get(at)));
          if (number.find() && number.group(1).compareTo(step.number()) >= 0) {
            found = at;
            same = number.group(1).equals(step.number());
          }
        }
      }
      if (!same) {
        List<Heading> missing = new ArrayList<>();
        for (int j = i; j < steps.size(); j++) {
          missing.add(new Heading(levels.stars(level + j), steps.get(j).title()));
        }
        return new DateTree(above, missing, found, levels.stars(level + steps.size() - 1));
      }
      above = found;
      start = found + 1;
      end = OutlinePaths.subtreeEnd(entries, found);
    }
    return new DateTree(above, List.of(), -1, entries.get(above).level());
  }

  private static List<Step> steps(LocalDate day, Locale language) {
    List<String> titles = titles(day, language);
    return List.of(
        year(day.getYear()),
        new Step(number(titles.get(1)), titles.get(1), MONTH),
        new Step(number(titles.get(2)), titles.get(2), DAY));
  }

  private static Step year(int number) {
    String year = String.format(Locale.ROOT, "%04d", number);
    return new Step(year, year, YEAR);
  }

  private static String number(String title) {
    return title.substring(0, title.indexOf(' '));
  }

  /** Returns the titles that Org gives to the headings of a day: year, month and day. */
  static List<String> titles(LocalDate day, Locale language) {
    String year = String.format(Locale.ROOT, "%04d", day.getYear());
    String month = String.format(Locale.ROOT, "%s-%02d", year, day.getMonthValue());
    String date = String.format(Locale.ROOT, "%s-%02d", month, day.getDayOfMonth());
    return List.of(
        year,
        month + " " + day.getMonth().getDisplayName(TextStyle.FULL, language),
        date + " " + day.getDayOfWeek().getDisplayName(TextStyle.FULL, language));
  }

  /** Returns the first heading that has the property, whatever its value; -1 for none. */
  private static int holder(Document document) {
    SourceText source = document.source();
    List<Entry> entries = document.allEntries();
    for (int i = 0; i < entries.size(); i++) {
      if (entries.get(i).propertyDrawer().stream()
          .flatMap(drawer -> drawer.properties().stream())
          .flatMap(line -> line.name(source).stream())
          .anyMatch(name -> PropertyDrawer.isSameKey(source.text(name), PROPERTY))) {
        return i;
      }
    }
    return -1;
  }

  /** Writes what is missing, in the file that the tree was found in. */
  Outcome plan(Situation situation) {
    if (missing.isEmpty()) {
      return new Outcome.NoChange();
    }
    Document document = situation.file().document();
    PlanBuilder plan = new PlanBuilder(document);
    HeadingPlace place =
        new HeadingPlace(
            document.source(),
            place(document),
            situation.preferences().format().blankBeforeNewEntry());
    create(place, document);
    place.write(
        plan,
        missing.stream().map(Heading::outline).toList(),
        false,
        situation.file().settings().syntax());
    return plan.build();
  }

  /** Creates what is missing at a place that {@link #place} gave. */
  void create(HeadingPlace place, Document document) {
    if (entry >= 0) {
      Entry above = document.allEntries().get(entry);
      place.narrow(Headline.place(document.source(), above).start(), above.span().end());
    }
    boolean atEnd = before < 0;
    for (Heading heading : missing) {
      place.createHeading(heading.text(), atEnd);
      atEnd = true;
    }
  }

  /** Returns where the first missing heading goes: the start of a line, or the end of the file. */
  int place(Document document) {
    if (before >= 0) {
      return Headline.place(document.source(), document.allEntries().get(before)).start();
    }
    return entry >= 0 ? document.allEntries().get(entry).span().end() : document.source().length();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "DateTree[entry=" + entry + ", missing=" + missing.size() + "]";
  }
}
