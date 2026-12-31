package orgami.engine.links;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.IdHolder;
import orgami.engine.links.Abbreviations.Expansion;
import orgami.engine.links.FileTargets.Spot;
import orgami.engine.links.Resolution.External;
import orgami.engine.links.Resolution.ToEntry;
import orgami.engine.links.Resolution.ToFile;
import orgami.engine.links.Resolution.ToPlace;
import orgami.engine.links.Resolution.Unresolved;
import orgami.engine.links.Resolution.Unresolved.Reason;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Says where a link leads, as Emacs does with its default settings (oracle {@code links/}), but
 * never creates a heading or a file. In one case it leads where Emacs finds nothing: a link by a
 * name that its own file does not have leads to the note of that name, as {@link NoteName} says.
 * Immutable and pure: whether a file exists is what the index says, and a look-up costs a few
 * accesses to tables.
 */
public final class LinkResolver {
  private static final String OPTION = "::";
  private static final Pattern LINE_NUMBER = Pattern.compile("[0-9]+");
  private static final Pattern CODE_REFERENCE = Pattern.compile("\\(.*\\)", Pattern.DOTALL);
  private static final Pattern REGULAR_EXPRESSION = Pattern.compile("/.*/", Pattern.DOTALL);

  private final LinkIndex index;
  private final List<Path> roots;
  private final Path home;
  private final Predicate<Path> isNote;
  private final LinkedDays days;

  /**
   * Makes a resolver for a workspace whose files are no notes.
   *
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @param home what {@code ~} stands for in the path of a link
   */
  public LinkResolver(LinkIndex index, List<Path> roots, Path home) {
    this(index, roots, home, _ -> false);
  }

  /**
   * @param isNote tells the files that a link can lead to by their names; it is asked of files of
   *     the index only
   */
  public LinkResolver(LinkIndex index, List<Path> roots, Path home, Predicate<Path> isNote) {
    this(index, roots, home, isNote, LinkedDays.NONE);
  }

  /**
   * @param days the days that links can lead to: see {@link #day}. A name that is one of them, and
   *     that of a note too, is that of the note only if this is not the note of a day.
   */
  public LinkResolver(
      LinkIndex index, List<Path> roots, Path home, Predicate<Path> isNote, LinkedDays days) {
    this.days = Objects.requireNonNull(days);
    this.index = Objects.requireNonNull(index);
    this.roots = roots.stream().map(Path::normalize).toList();
    this.home = Objects.requireNonNull(home);
    this.isNote = Objects.requireNonNull(isNote);
  }

  public LinkIndex index() {
    return index;
  }

  /**
   * Resolves a link of a file of the index.
   *
   * @throws IllegalArgumentException if the file is not in the index
   */
  public Resolution resolve(FoundLink found) {
    return index
        .workspace()
        .file(found.file())
        .map(file -> resolve(found.file(), source(file), found.link()))
        .orElseThrow(() -> new IllegalArgumentException("not a file of the index"));
  }

  /**
   * Returns a resolver for the workspace as it would be with another text of one of its files, such
   * as the one in an editor once it is saved.
   */
  public LinkResolver with(OrgFile file) {
    return new LinkResolver(
        index.update(index.workspace().with(FileIndex.of(file))), roots, home, isNote, days);
  }

  /**
   * Resolves a link of a text that may differ from the file, such as that of an editor. The places
   * it can lead to are still those of the index, in this file too, and so are the abbreviations
   * that {@code #+LINK:} lines define; {@link #with} gives those of the text.
   *
   * @param from the file that has the link, or will have it
   * @param source the text that the link was parsed from
   */
  public Resolution resolve(Path from, SourceText source, Link link) {
    return switch (written(from, source, link)) {
      case Written.Plain(SourceText text, Link plain) -> follow(from, text, plain);
      case Written.Computed _ -> Unresolved.of(Reason.COMPUTED_ABBREVIATION);
      case Written.Nothing _ -> Unresolved.of(Reason.UNSUPPORTED_SEARCH);
    };
  }

  /**
   * Returns the day that a link leads to, whether this day has a note or not. {@link #resolve} says
   * where the same link leads in the files, which is nowhere without a note. A link leads to a day
   *
   * <ul>
   *   <li>by the name of the day, unless its own file or a note that is not that of a day has it;
   *   <li>by the file of the note, however it names the file, but not to a place in this file;
   *   <li>by the heading of the day in the date tree of the notes.
   * </ul>
   *
   * @param from the file that has the link
   * @param source the text that the link was parsed from
   */
  public Optional<LocalDate> day(Path from, SourceText source, Link link) {
    if (!(written(from, source, link) instanceof Written.Plain(SourceText text, Link plain))) {
      return Optional.empty();
    }
    String path = plain.pathText(text);
    Optional<LocalDate> named =
        plain.kind() == Link.Kind.FUZZY ? days.named(path) : Optional.empty();
    return switch (follow(from, text, plain)) {
      case ToFile(Path file) -> days.ofFile(file).map(day -> named.orElse(day));
      case ToEntry(EntryInfo entry) -> days.ofHeading(entry);
      case ToPlace _, External _ -> Optional.empty();
      case Unresolved(Reason reason, Optional<Path> missing) ->
          switch (reason) {
            case NO_SUCH_TARGET -> named;
            case NOT_A_WORKSPACE_FILE, OUTSIDE_WORKSPACE, SEVERAL_FILES_ALIKE ->
                missing.flatMap(days::ofFile).or(() -> missingHeading(from, text, plain));
            case NO_SUCH_HEADING -> missingHeading(from, text, plain);
            case NO_SUCH_ID,
                DUPLICATE_ID,
                NO_SUCH_CUSTOM_ID,
                COMPUTED_ABBREVIATION,
                UNSUPPORTED_SEARCH ->
                Optional.empty();
          };
    };
  }

  /** Does the same for a link of a file of the index. */
  public Optional<LocalDate> day(FoundLink found) {
    return index
        .workspace()
        .file(found.file())
        .flatMap(file -> day(found.file(), source(file), found.link()));
  }

  /** The day of a heading that a date tree does not have yet. */
  private Optional<LocalDate> missingHeading(Path from, SourceText source, Link link) {
    String path = link.pathText(source);
    return switch (link.kind()) {
      case HEADING -> days.ofTitle(from, path);
      case FILE ->
          file(from, path)
              .map(this::meant)
              .flatMap(file ->
                  link.search()
                      .map(search -> partText(link, search, source))
                      .filter(search -> search.startsWith("*"))
                      .map(search -> search.substring(1))
                      .flatMap(title -> days.ofTitle(file, title)));
      default -> Optional.empty();
    };
  }

  /**
   * Returns the file that a link is taken to mean, if no file has the name that it gives: the only
   * one whose path differs from it by the letter case or by the composition of accents alone. The
   * user is to be told, as this may be another file.
   */
  public Optional<Path> otherName(Path from, SourceText source, Link link) {
    return written(from, source, link) instanceof Written.Plain(SourceText text, Link plain)
            && plain.kind() == Link.Kind.FILE
        ? file(from, plain.pathText(text))
            .filter(file -> index.workspace().file(file).isEmpty())
            .map(index::alike)
            .filter(alike -> alike.size() == 1)
            .map(List::getFirst)
        : Optional.empty();
  }

  /**
   * What a link by a name can mean when its own file has no target, no name and no title with it.
   *
   * @param name the text of the link, one blank between its words
   * @param notes the notes that have it as their title or as the name of their file, those in the
   *     folder of the link first, then by path; the link leads to the first one
   * @param isCertain whether no other note of the same rank has the name: only one has it, or only
   *     one in the folder of the link. Else the user is to be told.
   */
  public record NoteName(String name, List<Path> notes, boolean isCertain) {
    public NoteName {
      notes = List.copyOf(notes);
    }

    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "NoteName[notes=" + notes.size() + "]";
    }
  }

  /**
   * Returns the notes that a link leads to by a name, or could if there was one; nothing for a link
   * that is not by a name, and for one that leads to a place of its own file.
   */
  public Optional<NoteName> noteName(Path from, SourceText source, Link link) {
    return written(from, source, link) instanceof Written.Plain(SourceText text, Link plain)
            && plain.kind() == Link.Kind.FUZZY
            && search(from, Optional.empty(), plain.pathText(text))
                instanceof Unresolved(Reason reason, _)
            && reason == Reason.NO_SUCH_TARGET
        ? Optional.of(noteName(from, plain.pathText(text)))
        : Optional.empty();
  }

  /**
   * Returns the notes that a link by a name can mean, once its own file has nothing of this name;
   * in the order of {@link NoteName}.
   *
   * @param from the file that has the link
   */
  public List<Path> notesNamed(Path from, String name) {
    return noteName(from, name).notes();
  }

  private NoteName noteName(Path from, String text) {
    List<Path> notes = notes(text);
    Path folder = from.getParent();
    List<Path> near = notes.stream().filter(note -> note.getParent().equals(folder)).toList();
    return new NoteName(
        FileTargets.words(text),
        near.isEmpty()
            ? notes
            : Stream.concat(near.stream(), notes.stream().filter(note -> !near.contains(note)))
                .toList(),
        near.size() == 1 || notes.size() < 2);
  }

  /** The notes of a name in the order of their paths; those of days only if there is no other. */
  private List<Path> notes(String name) {
    List<Path> notes = index.named(name).stream().filter(isNote).toList();
    if (days.named(name).isEmpty()) {
      return notes;
    }
    // The whole name of a file, which would lead to the day else.
    List<Path> all =
        notes.isEmpty()
            ? index.named(LinkedDays.withoutExtension(name)).stream().filter(isNote).toList()
            : notes;
    List<Path> others = all.stream().filter(note -> days.ofFile(note).isEmpty()).toList();
    return others.isEmpty() ? all : others;
  }

  /**
   * What a link to a file names.
   *
   * @param file the file that the link is taken to mean, or else the path that it gives
   * @param literal the path that it gives
   * @param written the text of that path, without what protects brackets
   * @param isAbbreviated whether a line {@code #+LINK:} says a part of it
   */
  record Named(Path file, Path literal, String written, boolean isAbbreviated) {
    /** Without the paths: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Named[isAbbreviated=" + isAbbreviated + "]";
    }
  }

  /** Returns the file that a link names, whether it exists or not; nothing for the other links. */
  Optional<Named> named(Path from, SourceText source, Link link) {
    if (!(written(from, source, link) instanceof Written.Plain(SourceText text, Link plain))
        || plain.kind() != Link.Kind.FILE) {
      return Optional.empty();
    }
    String path = plain.pathText(text);
    return file(from, path)
        .map(literal -> new Named(meant(literal), literal, path, text != source));
  }

  /** Does the same for a link of any place, where an abbreviation may not count. */
  Optional<Named> named(Path from, SourceText source, LinkPlace place) {
    Link link = place.link();
    if (place.isObject() || link.kind() != Link.Kind.FILE) {
      return place.isObject() ? named(from, source, link) : Optional.empty();
    }
    String path = link.pathText(source);
    return file(from, path).map(literal -> new Named(meant(literal), literal, path, false));
  }

  /** Returns the file that a path is taken to mean: itself, or the only one that is alike. */
  Path meant(Path literal) {
    if (index.workspace().file(literal).isPresent()) {
      return literal;
    }
    List<Path> alike = index.alike(literal);
    return alike.size() == 1 ? alike.getFirst() : literal;
  }

  /** The folders of the workspace. */
  List<Path> roots() {
    return roots;
  }

  /** What {@code ~} stands for. */
  Path home() {
    return home;
  }

  /** A link with its abbreviation written out. */
  private sealed interface Written {
    /** What the parser makes of it. */
    record Plain(SourceText source, Link link) implements Written {}

    /** A function would have to be run. */
    record Computed() implements Written {}

    /** It stands for no target at all. */
    record Nothing() implements Written {}
  }

  private Written written(Path from, SourceText source, Link link) {
    Optional<Expansion> expansion =
        link.form() == Link.Form.BRACKET
            ? index
                .workspace()
                .file(from)
                .map(file -> file.outline().file().settings().linkAbbreviations())
                .filter(known -> !known.isEmpty())
                .flatMap(
                    known -> Abbreviations.expand(partText(link, link.target(), source), known))
            : Optional.empty();
    return expansion
        .<Written>map(found ->
            switch (found) {
              case Expansion.Computed _ -> new Written.Computed();
              case Expansion.Target(String text) -> parsed(text);
            })
        .orElseGet(() -> new Written.Plain(source, link));
  }

  /** Has the parser read a target, as if it was between brackets. */
  private static Written parsed(String target) {
    if (target.isBlank()) {
      return new Written.Nothing();
    }
    SourceText source = SourceText.of(LinkWriter.text(target, ""));
    Span whole = new Span(0, source.length());
    return InlineParser.parse(source, whole).stream()
        .filter(object -> object instanceof Link && object.span().equals(whole))
        .<Written>map(link -> new Written.Plain(source, (Link) link))
        .findFirst()
        .orElseGet(Written.Nothing::new);
  }

  private Resolution follow(Path from, SourceText source, Link link) {
    String path = link.pathText(source);
    return switch (link.kind()) {
      case EXTERNAL ->
          new External(
              link.type().map(source::text).map(OrgCharacters::foldCase).orElseThrow(), path);
      case ID -> byIdentifier(from, path);
      case FILE -> byPath(from, path, link.search().map(search -> partText(link, search, source)));
      case CUSTOM_ID -> search(from, Optional.empty(), "#" + path);
      case HEADING -> search(from, Optional.empty(), "*" + path);
      case FUZZY -> byName(from, path);
      case CODE_REFERENCE -> Unresolved.of(Reason.UNSUPPORTED_SEARCH);
    };
  }

  /** The file of the link comes first, as in Org, which knows no other place for a name. */
  private Resolution byName(Path from, String name) {
    Resolution inFile = search(from, Optional.empty(), name);
    return inFile instanceof Unresolved(Reason reason, _) && reason == Reason.NO_SUCH_TARGET
        ? noteName(from, name).notes().stream()
            .findFirst()
            .<Resolution>map(ToFile::new)
            .orElse(inFile)
        : inFile;
  }

  /** A part of a target is written as a path is: with the same protected brackets and line ends. */
  private static String partText(Link link, Span part, SourceText source) {
    return new Link(
            link.span(),
            link.form(),
            Link.Kind.FUZZY,
            part,
            Optional.empty(),
            part,
            Optional.empty(),
            Optional.empty())
        .pathText(source);
  }

  /**
   * What follows {@code ::} is searched for in the entry with its children, or in the whole file if
   * the file has the identifier. A line number is no search here.
   */
  private Resolution byIdentifier(Path from, String target) {
    int option = target.indexOf(OPTION);
    String id = option < 0 ? target : target.substring(0, option);
    List<IdHolder> holders = index.workspace().linkedBy(from, id);
    if (holders.isEmpty() && option >= 0) {
      option = -1;
      holders = index.workspace().linkedBy(from, target);
    }
    if (holders.size() != 1) {
      return Unresolved.of(holders.isEmpty() ? Reason.NO_SUCH_ID : Reason.DUPLICATE_ID);
    }
    IdHolder holder = holders.getFirst();
    if (option >= 0) {
      return search(holder.file(), holder.entry(), target.substring(option + OPTION.length()));
    }
    return holder.entry().<Resolution>map(ToEntry::new).orElseGet(() -> new ToFile(holder.file()));
  }

  private Resolution byPath(Path from, String written, Optional<String> option) {
    Optional<Path> named = file(from, written);
    if (named.isEmpty()) {
      return Unresolved.of(Reason.NOT_A_WORKSPACE_FILE);
    }
    List<Path> alike =
        index.workspace().file(named.get()).isPresent()
            ? List.of(named.get())
            : index.alike(named.get());
    if (alike.size() > 1) {
      return new Unresolved(Reason.SEVERAL_FILES_ALIKE, named);
    }
    Path file = alike.isEmpty() ? named.get() : alike.getFirst();
    Optional<FileIndex> known = index.workspace().file(file);
    if (known.isEmpty()) {
      boolean inside = roots.stream().anyMatch(file::startsWith);
      return new Unresolved(inside ? Reason.NOT_A_WORKSPACE_FILE : Reason.OUTSIDE_WORKSPACE, named);
    }
    if (option.isEmpty()) {
      return new ToFile(file);
    }
    return LINE_NUMBER.matcher(option.get()).matches()
        ? line(known.get(), option.get())
        : search(file, Optional.empty(), option.get());
  }

  /** Returns the file that a path means; nothing if the system has no such path. */
  Optional<Path> file(Path from, String written) {
    if (written.isEmpty()) {
      return Optional.of(from);
    }
    try {
      if (written.startsWith("~")) {
        // The home of another user is not known here.
        return written.equals("~") || written.startsWith("~/")
            ? Optional.of(
                home.resolve(written.substring(Math.min(2, written.length()))).normalize())
            : Optional.empty();
      }
      return Optional.of(from.resolveSibling(written).normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /** Lines are counted from 1; 0 is the first one, and a number too large the end of the file. */
  private static Resolution line(FileIndex file, String digits) {
    SourceText source = source(file);
    String number = digits.replaceFirst("^0+", "");
    // Longer than any number of lines that fits in an int.
    int line =
        number.length() > 9 ? Integer.MAX_VALUE : number.isEmpty() ? 1 : Integer.parseInt(number);
    Span span =
        line > source.lineCount()
            ? new Span(source.length(), source.length())
            : source.lineSpan(line - 1);
    return new ToPlace(
        file.outline().file().path(), entryAt(file, span.start()), ToPlace.Kind.LINE, span);
  }

  private static Optional<EntryInfo> entryAt(FileIndex file, int offset) {
    List<EntryInfo> entries = file.outline().entries();
    int low = 0;
    int high = entries.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (entries.get(middle).entry().span().start() <= offset) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low == 0 ? Optional.empty() : Optional.of(entries.get(low - 1));
  }

  /**
   * Looks for a text in a file as {@code org-link-search}: {@code #} and a custom identifier,
   * {@code *} and a title, or anything else, which is first a target, then a name, then a title,
   * wherever they are (V-04, oracle {@code links/fuzzy/order.org}). Text of the body is never
   * found.
   *
   * @param within the entry to stay in, with its children
   */
  private Resolution search(Path file, Optional<EntryInfo> within, String text) {
    if (text.isBlank()
        || CODE_REFERENCE.matcher(text).matches()
        || REGULAR_EXPRESSION.matcher(text).matches()) {
      return Unresolved.of(Reason.UNSUPPORTED_SEARCH);
    }
    boolean customId = text.startsWith("#");
    boolean heading = text.startsWith("*");
    Reason failure =
        customId
            ? Reason.NO_SUCH_CUSTOM_ID
            : heading ? Reason.NO_SUCH_HEADING : Reason.NO_SUCH_TARGET;
    Optional<FileTargets> targets = index.targets(file);
    if (targets.isEmpty()) {
      return Unresolved.of(failure);
    }
    FileTargets found = targets.get();
    Span scope =
        within.map(entry -> entry.entry().span()).orElseGet(() -> new Span(0, Integer.MAX_VALUE));
    Optional<Resolution> result;
    if (customId) {
      result = found.customId(text.substring(1), scope).map(spot -> entryOrFile(file, spot));
    } else if (heading) {
      result = found.title(text.substring(1), scope).map(spot -> entryOrFile(file, spot));
    } else {
      result =
          found
              .target(text, scope)
              .map(spot -> place(file, ToPlace.Kind.TARGET, spot))
              .or(() -> found.name(text, scope).map(spot -> place(file, ToPlace.Kind.NAME, spot)))
              .or(() -> found.title(text, scope).map(spot -> entryOrFile(file, spot)));
    }
    return result.orElseGet(() -> Unresolved.of(failure));
  }

  private static Resolution entryOrFile(Path file, Spot spot) {
    return spot.entry().<Resolution>map(ToEntry::new).orElseGet(() -> new ToFile(file));
  }

  private static Resolution place(Path file, ToPlace.Kind kind, Spot spot) {
    return new ToPlace(file, spot.entry(), kind, spot.span());
  }

  private static SourceText source(FileIndex file) {
    return file.outline().file().document().source();
  }
}
