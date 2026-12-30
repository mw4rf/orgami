package orgami.engine.links;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WrittenPath;
import orgami.engine.links.LinkChanges.Reason;
import orgami.engine.links.LinkResolver.Named;
import orgami.engine.operations.ArchivePaths;
import orgami.engine.operations.ChangePaths;
import orgami.engine.operations.ChangePaths.NewText;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Trees;

/**
 * What a move makes of the paths in a file. A path that names the same file as before is left as it
 * is; any other one is written again in the style that it has: relative, from {@code ~}, or
 * absolute. Immutable and pure.
 */
final class MovedPaths implements ChangePaths.Finder {
  /** What a path is a part of. */
  enum Kind {
    LINK,
    /** A line {@code #+ARCHIVE:} or a property {@code ARCHIVE}. */
    ARCHIVE,
    /** A line {@code #+INCLUDE:} or {@code #+SETUPFILE:}, which orgami does not read. */
    INCLUDED
  }

  /**
   * A path that must be another one after the move.
   *
   * @param change nothing if it cannot be written
   * @param reason why not
   */
  record Lost(Kind kind, Optional<NewText> change, Optional<Reason> reason) {
    static Lost left(Kind kind, Reason reason) {
      return new Lost(kind, Optional.empty(), Optional.of(reason));
    }

    static Lost changed(Kind kind, Optional<NewText> change) {
      return new Lost(
          kind, change, change.isPresent() ? Optional.empty() : Optional.of(Reason.NOT_WRITABLE));
    }
  }

  private static final Pattern INCLUDED = Pattern.compile("\"([^\"]*)\".*|(\\S+).*");
  private static final Pattern ADDRESS = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]+://.*");
  private static final Pattern SLASHES = Pattern.compile("^/*");

  private final LinkResolver resolver;
  private final FileMove move;
  private final OtherNames names;

  /** The title that the file which moves gets with its new name, if it gets one. */
  private final Optional<String> title;

  MovedPaths(LinkResolver resolver, OtherNames names, FileMove move, Optional<String> title) {
    this.names = Objects.requireNonNull(names);
    this.title = title;
    this.resolver = Objects.requireNonNull(resolver);
    this.move = Objects.requireNonNull(move);
  }

  @Override
  public List<NewText> changes(OrgFile file) {
    FileOutline outline = FileOutline.of(file);
    return Stream.concat(
            lost(outline).stream().map(Lost::change).flatMap(Optional::stream),
            title
                .filter(_ -> file.path().equals(move.from()))
                .flatMap(text -> titlePlace(outline).map(place -> new NewText(place, text)))
                .stream())
        .toList();
  }

  /** Returns where the title of a file is, if it is on one line and has no link. */
  static Optional<Span> titlePlace(FileOutline outline) {
    Document document = outline.file().document();
    List<Span> found =
        Trees.all(document, KeywordLine.class).stream()
            .filter(line ->
                line.key()
                    .map(document.source()::text)
                    .filter("TITLE"::equalsIgnoreCase)
                    .isPresent())
            .flatMap(line -> line.value().stream())
            .toList();
    if (found.size() != 1) {
      return Optional.empty();
    }
    Span place = found.getFirst();
    return !InlineParser.links(document.source(), place).isEmpty()
        ? Optional.empty()
        : Optional.of(place);
  }

  /**
   * Every link must still be one, and say what was meant. The new text of a link was read by itself
   * before; what is around it may change how it is read.
   */
  @Override
  public boolean isRight(OrgFile before, OrgFile after) {
    SourceText old = before.document().source();
    SourceText now = after.document().source();
    FileOutline outline = FileOutline.of(before);
    List<LinkPlace> links = LinkPlace.all(outline);
    Map<Integer, Lost> lost = lost(outline, links);
    List<LinkPlace> read = LinkPlace.all(FileOutline.of(after));
    if (links.size() != read.size()) {
      return false;
    }
    for (int i = 0; i < links.size(); i++) {
      Link link = links.get(i).link();
      Link same = read.get(i).link();
      if (!Objects.equals(link.description().map(old::text), same.description().map(now::text))
          || !Objects.equals(link.search().map(old::text), same.search().map(now::text))
              && link.form() == same.form()
          || link.kind() != same.kind()) {
        return false;
      }
      Optional<Path> meant = lostPath(before.path(), old, links.get(i));
      if (meant.isEmpty()
          ? !old.text(link.target()).equals(now.text(same.target()))
          : !resolver.file(move.follow(before.path()), same.pathText(now)).equals(meant)
              && lost.get(i).change().isPresent()) {
        return false;
      }
    }
    return true;
  }

  /** Returns the paths of a file that lead elsewhere after the move, in the order of the text. */
  List<Lost> lost(FileOutline outline) {
    OrgFile file = outline.file();
    Document document = file.document();
    SourceText source = document.source();
    List<Lost> lost = new ArrayList<>(lost(outline, LinkPlace.all(outline)).values());
    Trees.walk(
        document,
        node -> {
          if (node instanceof KeywordLine line) {
            line.value().ifPresent(value -> line(file.path(), source, line, value, lost));
          } else if (node instanceof NodeProperty property
              && property.key().map(source::text).filter("ARCHIVE"::equalsIgnoreCase).isPresent()) {
            property.value().ifPresent(value -> archive(file.path(), source, value, lost));
          }
          return true;
        });
    return lost;
  }

  // --- Links ------------------------------------------------------------------

  /** Returns those of the links that lead elsewhere after the move, by their place in the list. */
  private Map<Integer, Lost> lost(FileOutline outline, List<LinkPlace> links) {
    SourceText source = outline.file().document().source();
    Path from = outline.file().path();
    Map<Integer, Lost> lost = new TreeMap<>();
    SortedMap<Integer, NewText> changes = new TreeMap<>();
    for (int i = 0; i < links.size(); i++) {
      if (lostPath(from, source, links.get(i)).isPresent()) {
        int place = i;
        Lost link = link(from, source, links.get(i));
        lost.put(i, link);
        link.change().ifPresent(change -> changes.put(place, change));
      }
    }
    PlacesAround.refused(outline, links, changes)
        .forEach(place -> lost.put(place, Lost.left(Kind.LINK, Reason.IN_CODE)));
    return lost;
  }

  /** Returns the file that a link must lead to after the move, if its text leads elsewhere then. */
  private Optional<Path> lostPath(Path from, SourceText source, LinkPlace place) {
    Link link = place.link();
    if (link.kind() != Link.Kind.FILE && link.form() != Link.Form.BRACKET) {
      return Optional.empty();
    }
    return resolver
        .named(from, source, place)
        .flatMap(named -> lost(from, named.written(), named.literal(), named.file()));
  }

  /**
   * @param literal the path that the text gives before the move
   * @param file the file that is meant by it
   * @return the path to write, which may be one of its other names
   */
  private Optional<Path> lost(Path from, String written, Path literal, Path file) {
    Optional<Path> then = resolver.file(move.follow(from), written);
    Optional<Path> behind = names.place(literal).map(resolver::meant).filter(move::moves);
    if (behind.isPresent()) {
      Path place = move.follow(behind.get());
      OtherNames left = names.after(move);
      return then.map(left::follow).equals(Optional.of(place))
          ? Optional.empty()
          : Optional.of(left.like(literal, place));
    }
    Path wanted = move.follow(file);
    boolean leads =
        then.equals(Optional.of(wanted))
            // A name that is not exactly that of the file still is as near to it.
            || wanted.equals(file) && then.equals(Optional.of(literal));
    return leads ? Optional.empty() : Optional.of(wanted);
  }

  private Lost link(Path from, SourceText source, LinkPlace place) {
    Link link = place.link();
    Named named = resolver.named(from, source, place).orElseThrow();
    if (named.isAbbreviated() || place.hold() == LinkPlace.Hold.ABBREVIATION) {
      return Lost.left(Kind.LINK, Reason.ABBREVIATED);
    }
    if (place.hold() == LinkPlace.Hold.INCLUDED || place.hold() == LinkPlace.Hold.FIXED) {
      return place.hold() == LinkPlace.Hold.INCLUDED
          ? Lost.left(Kind.INCLUDED, Reason.INCLUDED)
          : Lost.left(Kind.LINK, Reason.NOT_WRITABLE);
    }
    Path wanted = lostPath(from, source, place).orElseThrow();
    String raw = source.text(link.path());
    // An address may have three slashes before a path that starts at the root.
    String old = named.written();
    String path =
        path(old, from, wanted, link.type().isEmpty() && link.form() == Link.Form.BRACKET);
    String prefix =
        raw.startsWith("//") && !old.startsWith("//")
            ? SLASHES.matcher(raw).results().findFirst().orElseThrow().group()
            : "";
    String full =
        prefix.isEmpty() || !path.startsWith("/") ? prefix + path : prefix + path.substring(1);
    Optional<NewText> change = Optional.empty();
    if (full.chars().noneMatch(c -> c == '\n' || c == '\r')) {
      change = inPlace(source, link, full).filter(text -> leads(source, place, text, from, wanted));
      if (change.isEmpty() && link.form() != Link.Form.BRACKET) {
        // Only between brackets may a path have blanks.
        change =
            Optional.of(new NewText(link.span(), LinkWriter.text(target(source, link, full), "")))
                .filter(text -> leads(source, place, text, from, wanted));
      }
    }
    if (place.hold() == LinkPlace.Hold.LOCATION) {
      // Emacs would make something else of the sign.
      change = change.filter(text -> text.text().indexOf('%') < 0);
    }
    return Lost.changed(Kind.LINK, change);
  }

  private static Optional<NewText> inPlace(SourceText source, Link link, String path) {
    if (link.form() != Link.Form.BRACKET) {
      return Optional.of(new NewText(link.path(), path));
    }
    String between = LinkWriter.text(path, "");
    return Optional.of(new NewText(link.path(), between.substring(2, between.length() - 2)));
  }

  /** The target of a link without brackets, with another path. */
  private static String target(SourceText source, Link link, String path) {
    return source.text(new Span(link.target().start(), link.path().start()))
        + path
        + source.text(new Span(link.path().end(), link.target().end()));
  }

  /** Reads a link with its new text by itself: it must be one, with the same search. */
  private boolean leads(
      SourceText source, LinkPlace place, NewText change, Path from, Path wanted) {
    Link link = place.link();
    String text =
        source.text(new Span(link.span().start(), change.place().start()))
            + change.text()
            + source.text(new Span(change.place().end(), link.span().end()));
    SourceText written = SourceText.of(text);
    Span whole = new Span(0, written.length());
    return InlineParser.parse(written, whole).stream()
        .filter(object -> object instanceof Link && object.span().equals(whole))
        .map(Link.class::cast)
        .anyMatch(read ->
            read.kind() == Link.Kind.FILE
                && read.search().isPresent() == link.search().isPresent()
                && resolver
                    .named(from, written, new LinkPlace(read, place.isObject(), place.hold()))
                    .filter(named ->
                        !named.isAbbreviated()
                            && resolver
                                .file(move.follow(from), named.written())
                                .equals(Optional.of(wanted)))
                    .isPresent());
  }

  // --- Lines and properties ---------------------------------------------------

  private void line(Path from, SourceText source, KeywordLine line, Span value, List<Lost> lost) {
    switch (line.key().map(source::text).orElse("").toUpperCase(Locale.ROOT)) {
      case "ARCHIVE" -> archive(from, source, value, lost);
      case "INCLUDE", "SETUPFILE" -> {
        Matcher parts = INCLUDED.matcher(source.text(value));
        if (parts.matches()) {
          String text = parts.group(1) != null ? parts.group(1) : parts.group(2);
          int search = text.indexOf("::");
          String path = search < 0 ? text : text.substring(0, search);
          if (!path.isBlank() && !ADDRESS.matcher(path).matches() && lost(from, path).isPresent()) {
            lost.add(Lost.left(Kind.INCLUDED, Reason.INCLUDED));
          }
        }
      }
      default -> {}
    }
  }

  private Optional<Path> lost(Path from, String path) {
    return resolver
        .file(from, path)
        .flatMap(literal -> lost(from, path, literal, resolver.meant(literal)));
  }

  private void archive(Path from, SourceText source, Span value, List<Lost> lost) {
    String location = source.text(value);
    Optional<Path> named = ArchivePaths.file(location, from, resolver.home());
    if (named.isEmpty()) {
      return;
    }
    String written = ArchivePaths.written(location).orElseThrow();
    lost(from, written, named.get(), resolver.meant(named.get()))
        .ifPresent(wanted -> {
          String text = ArchivePaths.with(location, path(written, from, wanted, false));
          // The heading stays, and may have links of its own.
          int heading = location.length() - location.indexOf("::");
          Span place = new Span(value.start(), value.end() - heading);
          Path after = move.follow(from);
          boolean leads =
              ArchivePaths.file(text, after, resolver.home()).equals(Optional.of(wanted));
          lost.add(
              Lost.changed(
                  Kind.ARCHIVE,
                  leads && text.lines().count() == 1
                      ? Optional.of(new NewText(place, text.substring(0, text.length() - heading)))
                      : Optional.empty()));
        });
  }

  // --- Paths ------------------------------------------------------------------

  /**
   * Writes the path of a file in the style of another one.
   *
   * @param from the file that has the path, before the move
   * @param isBare whether only a path that starts with a dot or a slash is one
   */
  private String path(String old, Path from, Path wanted, boolean isBare) {
    Path home = resolver.home();
    String path;
    if (old.startsWith("~")) {
      path =
          wanted.equals(home)
              ? "~"
              : wanted.startsWith(home)
                  ? "~/" + WrittenPath.of(home.relativize(wanted))
                  : WrittenPath.of(wanted);
    } else if (isAbsolute(old, from)) {
      path = WrittenPath.of(wanted);
    } else {
      path = LinkWriter.relative(move.follow(from), wanted);
      if (path.isEmpty()) {
        path = ".";
      }
      boolean dotted = path.equals(".") || path.equals("..") || path.startsWith("./");
      if ((isBare || old.startsWith("./"))
          && !dotted
          && !path.startsWith("../")
          && Objects.equals(from.getRoot(), wanted.getRoot())) {
        path = "./" + path;
      }
      if (isBare && path.equals(".")) {
        path = "./";
      }
    }
    return old.endsWith("/") && !path.endsWith("/") ? path + "/" : path;
  }

  private static boolean isAbsolute(String path, Path system) {
    if (path.startsWith("/")) {
      return true;
    }
    try {
      return system.getFileSystem().getPath(path).isAbsolute();
    } catch (InvalidPathException e) {
      return false;
    }
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "MovedPaths[]";
  }
}
