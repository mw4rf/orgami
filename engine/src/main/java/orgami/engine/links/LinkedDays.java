package orgami.engine.links;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.notes.DayNotes;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;

/**
 * The days that links can name: by a date, by the name that the note of a day has or would have, by
 * its file, or by its heading in a date tree. Immutable and pure: whether a note is there does not
 * matter. {@link LinkResolver#day} says which of them a link leads to.
 */
public final class LinkedDays {
  /** No link leads to a day. */
  public static final LinkedDays NONE = new LinkedDays(false, List.of(), Optional.empty());

  private static final String EXTENSION = ".org";

  /** Years of four figures without a zero before them, as Org has them. */
  private static final Pattern DATE = Pattern.compile("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}");

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{[A-Za-z]+\\}");

  private final boolean dates;

  /** With the words for a day; each is there with its folders and without. */
  private final List<String> names;

  private final Optional<DayNotes> notes;

  private LinkedDays(boolean dates, List<String> names, Optional<DayNotes> notes) {
    this.dates = dates;
    this.names = names;
    this.notes = notes;
  }

  /**
   * @param roots the folders of the workspace, in the form of the paths of the index
   */
  public static LinkedDays of(NotePreferences preferences, Collection<Path> roots) {
    NotePreferences.Daily daily = preferences.daily();
    List<String> names =
        daily.mode() == NotePreferences.DailyMode.OFF
            ? List.of()
            : Stream.concat(Stream.of(daily.fileName()), daily.alsoNamed().stream())
                .flatMap(name -> Stream.of(name, name.substring(name.lastIndexOf('/') + 1)))
                .map(LinkedDays::withoutExtension)
                .distinct()
                .toList();
    return new LinkedDays(true, names, Optional.of(DayNotes.of(preferences, roots)));
  }

  /** Returns a name without {@code .org} at its end. */
  static String withoutExtension(String name) {
    int end = name.length() - EXTENSION.length();
    return end > 0 && name.regionMatches(true, end, EXTENSION, 0, EXTENSION.length())
        ? name.substring(0, end)
        : name;
  }

  /**
   * Returns the day of a name: a date such as {@code 2027-02-03}, or what {@code
   * notes.daily.file_name} or {@code also_named} make of a day, with or without {@code .org}.
   * Letter case and the blanks between the words do not matter, as for the name of a note.
   */
  public Optional<LocalDate> named(String text) {
    if (!dates) {
      return Optional.empty();
    }
    String name = withoutExtension(FileTargets.words(text));
    if (DATE.matcher(name).matches()) {
      return date(name);
    }
    return names.stream()
        .flatMap(pattern ->
            Placeholders.dayOf(pattern, name)
                .or(() -> Placeholders.dayOf(folded(pattern), name.toLowerCase(Locale.ROOT)))
                .stream())
        .findFirst();
  }

  /** Returns the day that a date of the form {@code 2027-02-03} is; nothing for another text. */
  static Optional<LocalDate> date(String text) {
    if (!DATE.matcher(text).matches()) {
      return Optional.empty();
    }
    try {
      return Optional.of(LocalDate.parse(text));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  /** Returns a name of the preferences in lower case, but for its words in braces. */
  private static String folded(String pattern) {
    Matcher words = PLACEHOLDER.matcher(pattern);
    StringBuilder text = new StringBuilder();
    int at = 0;
    while (words.find()) {
      text.append(pattern.substring(at, words.start()).toLowerCase(Locale.ROOT))
          .append(words.group());
      at = words.end();
    }
    return text.append(pattern.substring(at).toLowerCase(Locale.ROOT)).toString();
  }

  /** Returns the day that a file is the note of, or would be if it was there. */
  public Optional<LocalDate> ofFile(Path file) {
    return notes.flatMap(all -> all.dayOf(file));
  }

  /** Returns the day whose heading in a date tree an entry is. */
  public Optional<LocalDate> ofHeading(EntryInfo entry) {
    return notes.flatMap(all -> all.dayAt(entry));
  }

  /** Returns the day that a place is the note of: a whole file, or the heading of a date tree. */
  public Optional<LocalDate> ofPlace(Path file, Optional<EntryInfo> entry) {
    return entry.isPresent() ? ofHeading(entry.get()) : ofFile(file);
  }

  /** Returns the day of which a title would be the heading in a date tree. */
  Optional<LocalDate> ofTitle(Path file, String title) {
    return notes.flatMap(all -> all.dayTitled(file, title));
  }

  /** Describes the sizes only: names of files never reach a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkedDays[names=" + names.size() + "]";
  }
}
