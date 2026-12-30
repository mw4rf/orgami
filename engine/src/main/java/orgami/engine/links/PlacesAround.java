package orgami.engine.links;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.ChangePaths.NewText;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.TextPosition;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Node;

/**
 * Tells which links cannot get another path because of the places around them that orgami's reader
 * does not know ({@link UnreadPlaces}): code, formulas, calls, snippets, citations. In such a place
 * a link must keep its form, since brackets around it would change the code; and no new path may
 * end, open or cut one, wherever the link is.
 *
 * <p>What is within a link is no such place: Org reads the link first.
 */
final class PlacesAround {
  /** A part of a file whose places depend on nothing else: an entry, or a line of a property. */
  private record Part(Span span, Optional<Span> lines, List<Span> objects) {
    boolean has(Span place) {
      return span.start() <= place.start() && place.end() <= span.end();
    }
  }

  private final SourceText source;
  private final Part part;
  private final List<Span> before;

  private PlacesAround(SourceText source, Part part) {
    this.source = source;
    this.part = part;
    this.before = UnreadPlaces.each(source.text(), part.lines(), part.objects());
  }

  /**
   * Returns the links that must stay as they are.
   *
   * @param links those of the file
   * @param changes what would be changed of some of them, by their place in the list
   */
  static Set<Integer> refused(
      FileOutline outline, List<LinkPlace> links, SortedMap<Integer, NewText> changes) {
    Set<Integer> refused = new TreeSet<>();
    if (changes.isEmpty()) {
      return refused;
    }
    SourceText source = outline.file().document().source();
    List<Part> parts = parts(outline);
    Map<Part, SortedMap<Integer, Change>> own = new LinkedHashMap<>();
    changes.forEach((index, change) -> {
      LinkPlace link = links.get(index);
      Part part = part(source, parts, link);
      own.computeIfAbsent(part, _ -> new TreeMap<>())
          .put(index, new Change(link.link().span(), change, isKept(link, change)));
    });
    own.forEach((part, wanted) -> refused.addAll(new PlacesAround(source, part).refused(wanted)));
    return refused;
  }

  /**
   * A link that would be changed.
   *
   * @param keepsForm whether only its path is
   */
  private record Change(Span link, NewText text, boolean keepsForm) {
    int growth() {
      return text.text().length() - text.place().length();
    }
  }

  private static boolean isKept(LinkPlace link, NewText change) {
    return change.place().equals(link.link().path());
  }

  // --- The parts of a file ----------------------------------------------------

  private static List<Part> parts(FileOutline outline) {
    List<Part> parts = new ArrayList<>();
    outline
        .file()
        .document()
        .zerothSection()
        .ifPresent(section -> parts.add(part(Optional.empty(), Optional.of(section))));
    for (Entry entry : outline.file().document().allEntries()) {
      Optional<Span> title = entry.headline().title();
      if (title.isPresent() || entry.section().isPresent()) {
        parts.add(part(title, entry.section()));
      }
    }
    return parts;
  }

  private static Part part(Optional<Span> title, Optional<? extends Node> body) {
    List<Span> objects = new ArrayList<>(title.stream().toList());
    body.ifPresent(node -> objects.addAll(ObjectTexts.of(node)));
    Optional<Span> lines = body.map(Node::span);
    int start = title.or(() -> lines).orElseThrow().start();
    return new Part(new Span(start, lines.or(() -> title).orElseThrow().end()), lines, objects);
  }

  /** Returns what is read with a link: where Org sees no objects, the lines that it is on. */
  private static Part part(SourceText source, List<Part> parts, LinkPlace link) {
    Span place = link.link().span();
    if (link.isObject()) {
      int low = 0;
      int high = parts.size();
      while (low < high) {
        int middle = (low + high) >>> 1;
        if (parts.get(middle).span().end() < place.end()) {
          low = middle + 1;
        } else {
          high = middle;
        }
      }
      if (low < parts.size()
          && parts.get(low).has(place)
          && parts.get(low).objects().stream()
              .anyMatch(text -> text.start() <= place.start() && place.end() <= text.end())) {
        return parts.get(low);
      }
    }
    TextPosition first = source.positionAt(place.start());
    TextPosition last = source.positionAt(place.end() - 1);
    Span lines = new Span(source.lineStart(first.line()), source.lineContentEnd(last.line()));
    return new Part(lines, Optional.empty(), List.of(lines));
  }

  // --- What the changes do ----------------------------------------------------

  private Set<Integer> refused(SortedMap<Integer, Change> wanted) {
    Set<Integer> refused = new TreeSet<>();
    List<Integer> possible = new ArrayList<>();
    wanted.forEach((index, change) -> {
      if (change.keepsForm() || !isInside(change.link())) {
        possible.add(index);
      } else {
        refused.add(index);
      }
    });
    if (areSame(possible.stream().map(wanted::get).toList())) {
      return refused;
    }
    // One of them at least does harm: each is tried with those that do none.
    List<Change> made = new ArrayList<>();
    for (int index : possible) {
      made.add(wanted.get(index));
      if (!areSame(made)) {
        made.removeLast();
        refused.add(index);
      }
    }
    return refused;
  }

  private boolean isInside(Span link) {
    return before.stream()
        .anyMatch(place ->
            place.start() < link.end() && link.start() < place.end() && !holds(link, place));
  }

  private static boolean holds(Span outer, Span inner) {
    return outer.start() <= inner.start() && inner.end() <= outer.end();
  }

  /** Returns whether the places after some changes are those of before, at their new offsets. */
  private boolean areSame(List<Change> made) {
    if (made.isEmpty()) {
      return true;
    }
    List<Change> changes =
        made.stream().sorted(Comparator.comparingInt(change -> change.link().start())).toList();
    int start = part.span().start();
    StringBuilder text = new StringBuilder(source.text(part.span()));
    for (Change change : changes.reversed()) {
      Span place = change.text().place();
      text.replace(place.start() - start, place.end() - start, change.text().text());
    }
    Moved moved = new Moved(start, changes);
    List<Span> links = changes.stream().map(Change::link).toList();
    List<Optional<Span>> expected = outside(before, links).stream().map(moved::span).toList();
    List<Span> after =
        UnreadPlaces.each(
            text.toString(),
            part.lines().map(moved::outer),
            part.objects().stream().map(moved::outer).toList());
    return expected.equals(
        outside(after, links.stream().map(moved::outer).toList()).stream()
            .map(Optional::of)
            .toList());
  }

  /** Returns the places that are not within one of the links. Both are in the order of the text. */
  private static List<Span> outside(List<Span> places, List<Span> links) {
    List<Span> found = new ArrayList<>();
    int next = 0;
    for (Span place : places) {
      while (next < links.size() && links.get(next).end() <= place.start()) {
        next++;
      }
      if (next == links.size() || !holds(links.get(next), place)) {
        found.add(place);
      }
    }
    return found;
  }

  /** Where the offsets of a file are in a part of it after some changes, in their order. */
  private static final class Moved {
    private final int start;
    private final int[] starts;
    private final int[] ends;
    private final int[] growths;

    Moved(int start, Collection<Change> changes) {
      this.start = start;
      this.starts = changes.stream().mapToInt(change -> change.text().place().start()).toArray();
      this.ends = changes.stream().mapToInt(change -> change.text().place().end()).toArray();
      this.growths = new int[starts.length + 1];
      int place = 0;
      for (Change change : changes) {
        growths[place + 1] = growths[place] + change.growth();
        place++;
      }
    }

    /** Returns nothing for an offset within a text that is changed. */
    private OptionalInt offset(int offset) {
      int low = 0;
      int high = starts.length;
      while (low < high) {
        int middle = (low + high) >>> 1;
        if (ends[middle] <= offset) {
          low = middle + 1;
        } else {
          high = middle;
        }
      }
      return low < starts.length && starts[low] < offset
          ? OptionalInt.empty()
          : OptionalInt.of(offset + growths[low] - start);
    }

    Optional<Span> span(Span span) {
      OptionalInt first = offset(span.start());
      OptionalInt last = offset(span.end());
      return first.isPresent() && last.isPresent()
          ? Optional.of(new Span(first.getAsInt(), last.getAsInt()))
          : Optional.empty();
    }

    /** Does it for a span that no change crosses. */
    Span outer(Span span) {
      return span(span).orElseThrow();
    }
  }
}
