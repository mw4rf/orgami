package orgami.engine.links;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.IdHolder;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.Resolution.Found;
import orgami.engine.links.Resolution.ToEntry;
import orgami.engine.links.Resolution.ToFile;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.notes.Notes;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Situation;
import orgami.engine.operations.Stamps;
import orgami.engine.preferences.LinkPreferences;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * Writes the text of a link to an entry or a file (plan/ORG-FORMAT.md §8). Pure: it changes
 * nothing.
 *
 * <p>Each link that it gives has been read again and followed by the {@link LinkResolver}: it leads
 * where it is meant to, and not to the first of two entries of one title. The path of a file is
 * written as {@code links.file_paths} says.
 */
public final class LinkWriter {
  /** What {@link LinkWriter} answers. */
  public sealed interface Written {
    /** The link can be inserted at once. */
    record Ready(String text) implements Written {
      /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
      @Override
      public String toString() {
        return "Ready[length=" + text.length() + "]";
      }
    }

    /**
     * The destination has no identifier yet. Submit the operation first, for the entry or for the
     * file; insert the text once it is written, and never before: the link would lead nowhere.
     *
     * @param entry nothing if the file as a whole gets the identifier
     * @param otherwise a link without identifier, for when the operation is refused, such as in a
     *     file that is read only
     */
    record AfterIdentifier(
        String text,
        Path file,
        Optional<EntryInfo> entry,
        EnsureId operation,
        Optional<String> otherwise)
        implements Written {
      /** Describes the size only, as {@link Ready} does. */
      @Override
      public String toString() {
        return "AfterIdentifier[length=" + text.length() + "]";
      }
    }

    /**
     * Without a new identifier no link leads there: another entry before this one has its title, or
     * it has none. {@link LinkWriter#withIdentifier} may be offered.
     */
    record Impossible() implements Written {}
  }

  private static final String ZERO_WIDTH_SPACE = "\u200B";
  private static final Pattern BRACKETS = Pattern.compile("](?=])|]\\z");
  private static final Pattern PROTECTED = Pattern.compile("(\\\\*)([\\[\\]]|\\z)");
  private static final Pattern LINE_BREAK = Pattern.compile("[ \\t]*[\\r\\n]+[ \\t]*");
  private static final Pattern BLANKS = Pattern.compile("[ \\f\\t\\n\\r\\x0B]+");
  private static final Pattern AROUND = Pattern.compile("\\A[ \\t\\n\\r]+|[ \\t\\n\\r]+\\z");
  private static final String CUSTOM_ID = "CUSTOM_ID";

  private final LinkResolver resolver;
  private final Preferences preferences;
  private final Supplier<String> ids;

  /**
   * @param ids gives the identifiers that are to be added, such as {@code NewIdentifiers}
   */
  public LinkWriter(LinkResolver resolver, Preferences preferences, Supplier<String> ids) {
    this.resolver = Objects.requireNonNull(resolver);
    this.preferences = Objects.requireNonNull(preferences);
    this.ids = Objects.requireNonNull(ids);
  }

  /**
   * Returns a link as {@code org-link-make-string} writes it (oracle {@code link-insert-*}).
   * Brackets of the target are protected by backslashes. In the description, a zero width space
   * goes between two closing brackets and after one at the end, where Org would end the link.
   *
   * <p>Unlike Emacs, which leaves two of three closing brackets together and so breaks the link,
   * this separates them all; and it writes a description of several lines on one.
   *
   * @param target what is between the first brackets, such as {@code file:a.org::*Title}
   * @param description blank for none
   * @throws IllegalArgumentException if the target is blank or has several lines
   */
  public static String text(String target, String description) {
    if (target.isBlank() || LINE_BREAK.matcher(target).find()) {
      throw new IllegalArgumentException("not the target of a link");
    }
    // The end of the text matches too, after its backslashes.
    String path =
        PROTECTED
            .matcher(target)
            .replaceAll(part ->
                Matcher.quoteReplacement(
                    part.group(1).repeat(2)
                        + (part.group(2).isEmpty() ? "" : "\\" + part.group(2))));
    String shown = LINE_BREAK.matcher(AROUND.matcher(description).replaceAll("")).replaceAll(" ");
    return shown.isBlank()
        ? "[[" + path + "]]"
        : "[[" + path + "][" + BRACKETS.matcher(shown).replaceAll("]" + ZERO_WIDTH_SPACE) + "]]";
  }

  /** Returns the title of an entry as a description: a link in it is replaced by what it shows. */
  public static String description(EntryInfo entry) {
    return description(entry.file().document().source(), entry.entry());
  }

  /**
   * The same for an entry of a text that is not in the index.
   *
   * @param source the text that the entry is in
   */
  public static String description(SourceText source, Entry entry) {
    String title = entry.headline().title().map(span -> shown(source, span)).orElse("");
    return BLANKS.matcher(title).replaceAll(" ").strip();
  }

  private static String shown(SourceText source, Span span) {
    StringBuilder text = new StringBuilder();
    int at = span.start();
    for (InlineObject object : InlineParser.all(source, span)) {
      if (object instanceof Link link && link.span().start() >= at) {
        text.append(source.text(new Span(at, link.span().start())))
            .append(source.text(link.description().orElse(link.target())));
        at = link.span().end();
      }
    }
    return text.append(source.text(new Span(at, span.end()))).toString();
  }

  /**
   * Writes a link to an entry of the index. With {@code ids.link_with_id} it is one by identifier,
   * which is added if need be; otherwise one by {@code CUSTOM_ID} or by title, in this order as in
   * Emacs, or else by an identifier that is there.
   *
   * @param from the file that will have the link
   */
  public Written toEntry(Path from, EntryInfo entry, String description) {
    return preferences.ids().linkWithId()
        ? withIdentifier(from, entry, description)
        : plain(from, entry.file().path(), Optional.of(entry), description)
            .<Written>map(Written.Ready::new)
            .orElseGet(Written.Impossible::new);
  }

  /**
   * Writes a link to a file of the index as a whole: by the identifier of the file with {@code
   * ids.link_with_id}, otherwise by its path.
   */
  public Written toFile(Path from, Path file, String description) {
    return preferences.ids().linkWithId()
        ? byIdentifier(from, file, Optional.empty(), description)
        : plain(from, file, Optional.empty(), description)
            .<Written>map(Written.Ready::new)
            .orElseGet(Written.Impossible::new);
  }

  /**
   * Writes a link to an entry by identifier whatever the preferences say, for a user who asks for
   * it: orgami adds no identifier by itself (plan/SAFETY.md §10).
   */
  public Written withIdentifier(Path from, EntryInfo entry, String description) {
    return byIdentifier(from, entry.file().path(), Optional.of(entry), description);
  }

  /**
   * Writes a link to a day.
   *
   * <ul>
   *   <li>If the day has a note, it is the link that {@link #toFile} or {@link #toEntry} writes to
   *       this note.
   *   <li>Else, with a file for each day, it is a link to the file that the note will have, which
   *       Emacs opens as a new one.
   *   <li>Else it is an inactive timestamp, for which Emacs shows the agenda of the day.
   * </ul>
   *
   * <p>It is an inactive timestamp too if no other link leads to the day.
   *
   * @param from the file that will have the link
   * @param shown the description; blank for the title of the note, or for the date without one
   * @param date the day in words, which a link to a file that is not there shows
   */
  public Written toDay(Path from, LocalDate day, String shown, String date) {
    List<Path> roots = resolver.roots();
    Optional<DailyNote> note =
        roots.isEmpty()
            ? Optional.empty()
            : new NoteWriter(preferences, ids).daily(resolver.index().workspace(), roots, day);
    Written written =
        switch (note.orElse(null)) {
          case DailyNote.InFile(Path file) ->
              toFile(from, file, shown.isBlank() ? title(file) : shown);
          case DailyNote.AtHeading(EntryInfo entry) ->
              toEntry(from, entry, shown.isBlank() ? description(entry) : shown);
          case DailyNote.Missing(Path file, _, boolean newFile)
              when newFile && isFilePerDay() && leadsTo(from, target(from, file), day) ->
              new Written.Ready(text(target(from, file), shown.isBlank() ? date : shown));
          case DailyNote.Missing _, DailyNote.Refused _ -> new Written.Impossible();
          case null -> new Written.Impossible();
        };
    return written instanceof Written.Impossible
        ? new Written.Ready(new Stamps(preferences.format()).inactive(day).format())
        : written;
  }

  /** A date tree may be a new file too, which has all the days. */
  private boolean isFilePerDay() {
    return preferences.notes().daily().mode() == NotePreferences.DailyMode.FILE_PER_DAY;
  }

  private String title(Path file) {
    return resolver
        .index()
        .workspace()
        .file(file)
        .map(index -> Notes.title(index.outline()))
        .orElse("");
  }

  private String target(Path from, Path file) {
    return target(preferences.links().filePaths(), resolver.home(), from, file, "");
  }

  /** Whether a link to a file that is not there leads to a day, once written and read. */
  private boolean leadsTo(Path from, String target, LocalDate day) {
    return !LINE_BREAK.matcher(target).find()
        && read(text(target, ""), (source, link) -> resolver.day(from, source, link))
            .equals(Optional.of(day));
  }

  private Written byIdentifier(
      Path from, Path file, Optional<EntryInfo> entry, String description) {
    Optional<String> existing =
        identifiers(file, entry)
            .flatMap(id -> verified(from, "id:" + id, description, file, entry).stream())
            .findFirst();
    if (existing.isPresent()) {
      return new Written.Ready(existing.get());
    }
    Optional<String> otherwise = plain(from, file, entry, description);
    FileIndex index = resolver.index().workspace().file(file).orElse(null);
    if (index != null) {
      String id = ids.get();
      EnsureId operation =
          new EnsureId(entry.isPresent() ? PropertyHolder.ENTRY : PropertyHolder.FILE, id);
      Situation situation =
          new Situation(
              index.outline().file(),
              entry
                  .map(one -> OptionalInt.of(index.outline().entries().indexOf(one)))
                  .orElseGet(OptionalInt::empty),
              preferences,
              // The operation does not look at the time.
              LocalDate.EPOCH.atStartOfDay());
      if (operation.plan(situation) instanceof Outcome.Planned) {
        return new Written.AfterIdentifier(
            text("id:" + id, description), file, entry, operation, otherwise);
      }
    }
    return otherwise.<Written>map(Written.Ready::new).orElseGet(Written.Impossible::new);
  }

  /** Returns the first link without new identifier that leads there. */
  private Optional<String> plain(
      Path from, Path file, Optional<EntryInfo> entry, String description) {
    List<String> searches = new ArrayList<>();
    if (entry.isEmpty()) {
      searches.add("");
    } else {
      entry.get().ownProperty(CUSTOM_ID).ifPresent(id -> searches.add("#" + id.text()));
      String title = FileTargets.words(FileTargets.title(entry.get()));
      if (!title.isBlank()) {
        searches.add("*" + title);
      }
    }
    Stream<String> targets =
        searches.stream()
            .map(search ->
                target(preferences.links().filePaths(), resolver.home(), from, file, search));
    return Stream.concat(targets, identifiers(file, entry).map(id -> "id:" + id))
        .flatMap(target -> verified(from, target, description, file, entry).stream())
        .findFirst();
  }

  /**
   * Returns the target of a link to a file, as {@code org-insert-link} writes it under {@code
   * org-link-file-path-type} (oracle {@code link-insert-relative-*} and {@code
   * link-insert-absolute-*}).
   *
   * @param from the file that will have the link
   * @param search a place in the file, such as {@code *Title}; empty for the whole file. In the
   *     file itself it is all that is written
   */
  public static String target(
      LinkPreferences.FilePaths written, Path home, Path from, Path file, String search) {
    if (from.equals(file) && !search.isEmpty()) {
      return search;
    }
    String path =
        switch (written) {
          case RELATIVE -> relative(from, file);
          case ABSOLUTE -> whole(home, file);
        };
    return "file:" + path + (search.isEmpty() ? "" : "::" + search);
  }

  /** The whole path, with {@code ~} for the home as {@code abbreviate-file-name} writes it. */
  private static String whole(Path home, Path file) {
    return file.startsWith(home) && !file.equals(home)
        ? "~/" + WrittenPath.of(home.relativize(file))
        : WrittenPath.of(file);
  }

  /** Between two drives of Windows no path is relative: the whole one is written, as by Org. */
  static String relative(Path from, Path file) {
    if (!Objects.equals(from.getRoot(), file.getRoot())) {
      return WrittenPath.of(file);
    }
    Path path = from.resolveSibling("").relativize(file);
    List<String> names = new ArrayList<>();
    path.forEach(name -> names.add(name.toString()));
    String text = String.join("/", names);
    return text.startsWith("~") ? "./" + text : text;
  }

  private Stream<String> identifiers(Path file, Optional<EntryInfo> entry) {
    return resolver.index().workspace().file(file).stream()
        .flatMap(index -> index.ids().values().stream())
        .flatMap(List::stream)
        .filter(holder -> holder.entry().equals(entry))
        .map(IdHolder::id)
        .sorted();
  }

  /** Returns the link if it leads to the place, once written and read. */
  private Optional<String> verified(
      Path from, String target, String description, Path file, Optional<EntryInfo> entry) {
    if (LINE_BREAK.matcher(target).find()) {
      return Optional.empty();
    }
    String text = text(target, description);
    return read(text, (source, link) -> Optional.of(resolver.resolve(from, source, link)))
        .filter(found -> isPlace(found, file, entry))
        .map(_ -> text);
  }

  /** Has a text read that is one link, and asks something of this link. */
  private static <T> Optional<T> read(
      String text, BiFunction<SourceText, Link, Optional<T>> question) {
    SourceText source = SourceText.of(text);
    Span whole = new Span(0, source.length());
    return InlineParser.parse(source, whole).stream()
        .filter(object -> object instanceof Link && object.span().equals(whole))
        .findFirst()
        .flatMap(link -> question.apply(source, (Link) link));
  }

  private static boolean isPlace(Resolution found, Path file, Optional<EntryInfo> entry) {
    return (entry.isPresent() ? found instanceof ToEntry : found instanceof ToFile)
        && ((Found) found).file().equals(file)
        && ((Found) found).entry().equals(entry);
  }
}
