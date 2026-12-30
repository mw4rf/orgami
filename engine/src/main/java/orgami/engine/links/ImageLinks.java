package orgami.engine.links;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.links.Abbreviations.Expansion;
import orgami.engine.links.ImageLink.Width;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.TableRow;

/**
 * The links of a parsed text that Org shows as images: those without a description, and those whose
 * description is itself the link of an image and nothing else, which is then the one that is shown
 * (oracle {@code attachments/images}). The text is read where it is asked for, once.
 *
 * <p>Pure but for what it remembers: to be used by one thread.
 */
public final class ImageLinks {
  private static final String ATTACHMENT = "attachment";
  private static final String CAPTION = "CAPTION";
  private static final String ATTRIBUTES = "ATTR_ORG";

  /** The keywords that belong to the element below them: {@code org-element} calls them so. */
  private static final Pattern AFFILIATED =
      Pattern.compile(
          "(?:caption|data|headers?|label|name|plot|resname|results?|source|srcname|tblname)"
              + "(?:\\[.*])?|attr_.*",
          Pattern.CASE_INSENSITIVE);

  /** A name in a line of attributes; its value goes to the next one. */
  private static final Pattern ATTRIBUTE =
      Pattern.compile("(?:^|[ \\t]+)(:[-a-zA-Z0-9_]+)(?=[ \\t]|$)");

  private static final Pattern POINTS =
      Pattern.compile("\\+?([0-9]+)(?:px)?", Pattern.CASE_INSENSITIVE);
  private static final Pattern PERCENT = Pattern.compile("\\+?([0-9]*\\.?[0-9]*)[0-9.]*%.*");
  private static final Pattern FRACTION = Pattern.compile("\\+?([0-9]*\\.[0-9]+).*");

  /** Org takes a fraction above it for a length of another kind. */
  private static final double LARGEST = 2;

  private final Document document;
  private final SourceText source;
  private final Map<String, String> abbreviations;

  /** By where a text starts. */
  private final Map<Integer, List<ImageLink>> read = new HashMap<>();

  /**
   * @param abbreviations those of the file: {@code Settings.linkAbbreviations}
   */
  public ImageLinks(Document document, Map<String, String> abbreviations) {
    this.document = document;
    this.source = document.source();
    this.abbreviations = Map.copyOf(abbreviations);
  }

  /** Returns those of the whole text, in order. */
  public List<ImageLink> all() {
    return in(new Span(0, source.length()));
  }

  /** Returns those that end on a line, from 0, in order; none if the text has no such line. */
  public List<ImageLink> endingOn(int line) {
    if (line >= source.lineCount()) {
      return List.of();
    }
    int start = source.lineStart(line);
    int end = source.lineContentEnd(line);
    return !mayHaveImage(start, end)
        ? List.of()
        : in(new Span(start, end)).stream()
            .filter(link -> link.span().end() > start && link.span().end() <= end)
            .toList();
  }

  /** Every line is asked for at each key: the parser reads only those that may have an image. */
  private boolean mayHaveImage(int start, int end) {
    String text = source.text();
    for (int at = text.indexOf('.', start, end); at >= 0; at = text.indexOf('.', at + 1, end)) {
      if (text.regionMatches(true, at + 1, "png", 0, 3)
          || text.regionMatches(true, at + 1, "jp", 0, 2)
          || text.regionMatches(true, at + 1, "gif", 0, 3)) {
        return true;
      }
    }
    // What an abbreviation stands for may have the extension.
    return !abbreviations.isEmpty() && text.indexOf("]]", start, end) >= 0;
  }

  private List<ImageLink> in(Span place) {
    List<ImageLink> found = new ArrayList<>();
    // Not recursive: the depth of a tree is limited by memory only.
    record Open(Container container, int next) {}

    List<Open> open = new ArrayList<>();
    open.add(new Open(document, firstEndingAfter(document.children(), place.start())));
    while (!open.isEmpty()) {
      Open last = open.removeLast();
      List<? extends Node> children = last.container().children();
      if (last.next() >= children.size()
          || children.get(last.next()).span().start() > place.end()) {
        continue;
      }
      open.add(new Open(last.container(), last.next() + 1));
      Node node = children.get(last.next());
      switch (node) {
        case Paragraph paragraph ->
            found.addAll(
                read.computeIfAbsent(
                    paragraph.span().start(),
                    _ -> images(paragraph.span(), width(children, last.next()))));
        case HeadlineLine headline -> headline.title().ifPresent(text -> add(text, found));
        case TableRow row -> row.cells().forEach(cell -> add(cell, found));
        case KeywordLine line -> {
          if (key(line).equalsIgnoreCase(CAPTION)) {
            line.value().ifPresent(text -> add(text, found));
          }
        }
        case Container container -> {
          if (container instanceof ListItem item) {
            item.term().ifPresent(text -> add(text, found));
          }
          open.add(new Open(container, firstEndingAfter(container.children(), place.start())));
        }
        default -> {}
      }
    }
    return found;
  }

  /** The children of a node are in order, and there may be very many. */
  private static int firstEndingAfter(List<? extends Node> nodes, int offset) {
    int low = 0;
    int high = nodes.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (nodes.get(middle).span().end() <= offset) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low;
  }

  private void add(Span text, List<ImageLink> found) {
    found.addAll(read.computeIfAbsent(text.start(), _ -> images(text, Optional.empty())));
  }

  private List<ImageLink> images(Span text, Optional<Width> width) {
    if (text.isEmpty()) {
      return List.of();
    }
    List<ImageLink> found = new ArrayList<>();
    int end = 0;
    for (var object : InlineParser.all(source, text)) {
      // What is inside a link is its description.
      if (object instanceof Link link && link.span().start() >= end) {
        end = link.span().end();
        shown(link)
            .ifPresent(image ->
                found.add(new ImageLink(link.span(), image.attached(), image.path(), width)));
      }
    }
    return List.copyOf(found);
  }

  /** The path of an image. */
  private record Image(boolean attached, String path) {}

  private Optional<Image> shown(Link link) {
    if (link.description().isEmpty()) {
      return image(link, source);
    }
    Span description = link.description().get();
    // For the parser a description has no link; the preview of Org reads it as a text of its own.
    return InlineParser.parse(source, description).stream()
        .filter(object -> object instanceof Link && object.span().equals(description))
        .findFirst()
        .flatMap(inner -> image((Link) inner, source));
  }

  private Optional<Image> image(Link link, SourceText from) {
    if (link.form() == Link.Form.BRACKET && from == source && !abbreviations.isEmpty()) {
      Optional<Expansion> expansion = Abbreviations.expand(target(link), abbreviations);
      if (expansion.isPresent()) {
        return expansion.get() instanceof Expansion.Target(String text)
            ? parsed(text)
            : Optional.empty();
      }
    }
    String path = link.pathText(from);
    boolean attached =
        link.kind() == Link.Kind.EXTERNAL
            && link.type()
                .map(from::text)
                .map(OrgCharacters::foldCase)
                .filter(ATTACHMENT::equals)
                .isPresent();
    return (attached || link.kind() == Link.Kind.FILE) && ImageLink.isImage(path)
        ? Optional.of(new Image(attached, path))
        : Optional.empty();
  }

  /** Written as a path is, with the same protected brackets and line ends. */
  private String target(Link link) {
    return new Link(
            link.span(),
            link.form(),
            Link.Kind.FUZZY,
            link.target(),
            Optional.empty(),
            link.target(),
            Optional.empty(),
            Optional.empty())
        .pathText(source);
  }

  /** Has the parser read what an abbreviation stands for, as if it was between brackets. */
  private Optional<Image> parsed(String target) {
    if (target.isBlank()) {
      return Optional.empty();
    }
    SourceText text = SourceText.of(LinkWriter.text(target, ""));
    return InlineParser.parse(text, new Span(0, text.length())).stream()
        .filter(object -> object instanceof Link && object.span().length() == text.length())
        .findFirst()
        .flatMap(link -> image((Link) link, text));
  }

  // The width

  private String key(KeywordLine line) {
    return line.key().map(source::text).orElse("");
  }

  /** What the lines directly above an element ask for; Org joins those of the same name. */
  private Optional<Width> width(List<? extends Node> siblings, int index) {
    List<String> attributes = new ArrayList<>();
    for (int at = index - 1;
        at >= 0
            && siblings.get(at) instanceof KeywordLine line
            && AFFILIATED.matcher(key(line)).matches();
        at--) {
      if (key(line).equalsIgnoreCase(ATTRIBUTES)) {
        attributes.add(line.value().map(source::text).orElse(""));
      }
    }
    return attributes.isEmpty()
        ? Optional.empty()
        : value(attributes.reversed().stream().collect(Collectors.joining(" ")))
            .flatMap(ImageLinks::width);
  }

  private static Optional<String> value(String attributes) {
    Matcher name = ATTRIBUTE.matcher(attributes);
    while (name.find()) {
      if (name.group(1).equals(":width")) {
        int start = name.end();
        return Optional.of(
            attributes.substring(start, name.find() ? name.start() : attributes.length()).strip());
      }
    }
    return Optional.empty();
  }

  /**
   * Reads a width as {@code org-display-inline-image--width}: points, a part of the text in percent
   * or as a fraction. Nothing for another one, such as {@code 4in}, and for one of nothing.
   */
  static Optional<Width> width(String value) {
    Matcher points = POINTS.matcher(value);
    if (points.matches()) {
      String digits = points.group(1).replaceFirst("^0+", "");
      return digits.isEmpty()
          ? Optional.empty()
          : Optional.of(
              new Width.Points(digits.length() > 9 ? Integer.MAX_VALUE : Integer.parseInt(digits)));
    }
    Matcher percent = PERCENT.matcher(value);
    if (percent.matches()) {
      return share(percent.group(1), 100).map(Width.Share::new);
    }
    Matcher fraction = FRACTION.matcher(value);
    return fraction.matches()
        ? share(fraction.group(1), 1).filter(part -> part <= LARGEST).map(Width.Share::new)
        : Optional.empty();
  }

  private static Optional<Double> share(String number, int whole) {
    return number.chars().anyMatch(c -> c >= '1' && c <= '9')
        ? Optional.of(Double.parseDouble(number) / whole)
        : Optional.empty();
  }
}
