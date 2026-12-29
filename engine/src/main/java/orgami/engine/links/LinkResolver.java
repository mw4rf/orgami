package orgami.engine.links;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.links.FileTargets.Spot;
import orgami.engine.links.LinkIndex.Holder;
import orgami.engine.links.Resolution.External;
import orgami.engine.links.Resolution.ToEntry;
import orgami.engine.links.Resolution.ToFile;
import orgami.engine.links.Resolution.ToPlace;
import orgami.engine.links.Resolution.Unresolved;
import orgami.engine.links.Resolution.Unresolved.Reason;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Says where a link leads, as Emacs does with its default settings (oracle {@code links/}), but
 * never creates a heading or a file. Immutable and pure: whether a file exists is what the index
 * says, and a look-up costs a few accesses to tables.
 */
public final class LinkResolver {
  private static final String OPTION = "::";
  private static final Pattern LINE_NUMBER = Pattern.compile("[0-9]+");
  private static final Pattern CODE_REFERENCE = Pattern.compile("\\(.*\\)", Pattern.DOTALL);
  private static final Pattern REGULAR_EXPRESSION = Pattern.compile("/.*/", Pattern.DOTALL);

  private final LinkIndex index;
  private final List<Path> roots;
  private final Path home;

  /**
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @param home what {@code ~} stands for in the path of a link
   */
  public LinkResolver(LinkIndex index, List<Path> roots, Path home) {
    this.index = Objects.requireNonNull(index);
    this.roots = roots.stream().map(Path::normalize).toList();
    this.home = Objects.requireNonNull(home);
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
   * Resolves a link of a text that may differ from the file, such as that of an editor. The places
   * it can lead to are still those of the index, in this file too.
   *
   * @param from the file that has the link, or will have it
   * @param source the text that the link was parsed from
   */
  public Resolution resolve(Path from, SourceText source, Link link) {
    String path = link.pathText(source);
    return switch (link.kind()) {
      case EXTERNAL ->
          new External(
              link.type().map(source::text).map(OrgCharacters::foldCase).orElseThrow(), path);
      case ID -> byIdentifier(from, path);
      case FILE ->
          byPath(from, path, link.search().map(search -> searchText(link, search, source)));
      case CUSTOM_ID -> search(from, Optional.empty(), "#" + path);
      case HEADING -> search(from, Optional.empty(), "*" + path);
      case FUZZY -> search(from, Optional.empty(), path);
      case CODE_REFERENCE -> Unresolved.of(Reason.UNSUPPORTED_SEARCH);
    };
  }

  /** The search is written as a path is: with the same protected brackets and line ends. */
  private static String searchText(Link link, Span search, SourceText source) {
    return new Link(
            link.span(),
            link.form(),
            Link.Kind.FUZZY,
            search,
            Optional.empty(),
            search,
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
    List<Holder> holders = holders(from, id);
    if (holders.isEmpty() && option >= 0) {
      option = -1;
      holders = holders(from, target);
    }
    if (holders.size() != 1) {
      return Unresolved.of(holders.isEmpty() ? Reason.NO_SUCH_ID : Reason.DUPLICATE_ID);
    }
    Holder holder = holders.getFirst();
    if (option >= 0) {
      return search(holder.file(), holder.entry(), target.substring(option + OPTION.length()));
    }
    return holder.entry().<Resolution>map(ToEntry::new).orElseGet(() -> new ToFile(holder.file()));
  }

  /**
   * Letter case tells files apart, but not entries of one file. An identifier that no file has as
   * written is looked for in the file of the link only.
   */
  private List<Holder> holders(Path from, String id) {
    List<Holder> exact = index.withId(id);
    return switch (exact.size()) {
      case 0 -> index.withIdInAnyCase(from, id);
      case 1 -> index.withIdInAnyCase(exact.getFirst().file(), id);
      default -> exact;
    };
  }

  private Resolution byPath(Path from, String written, Optional<String> option) {
    Optional<Path> named = file(from, written);
    if (named.isEmpty()) {
      return Unresolved.of(Reason.NOT_A_WORKSPACE_FILE);
    }
    Path file = named.get();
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
  private Optional<Path> file(Path from, String written) {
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
