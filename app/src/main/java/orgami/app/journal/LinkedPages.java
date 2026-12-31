package orgami.app.journal;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.Backlinks;
import orgami.engine.links.Backlinks.Backlink;
import orgami.engine.links.FoundLink;
import orgami.engine.links.LinkResolver;
import orgami.engine.links.Resolution.Found;

/**
 * The entries and the files that some pages link to, and those that link to them. A place inside
 * these pages is none of them. Immutable.
 *
 * @param to in the order of the text, each once, the first ones
 * @param from what links to the pages
 */
record LinkedPages(List<LinkedFrom.Row> to, LinkedFrom from) {
  static final LinkedPages NONE = new LinkedPages(List.of(), LinkedFrom.NONE);

  LinkedPages {
    to = List.copyOf(to);
  }

  /** An entry, or a file as a whole. */
  private record Place(Path file, Optional<EntryInfo> entry) {}

  /**
   * Reads the links of pages and resolves them, in the background.
   *
   * @param pages of the state of the files that {@code content} is; others are left out
   * @param backlinks of that state too, or nothing as long as they are not known
   * @param limit how many places each of the lists has at most
   */
  static LinkedPages of(
      List<PageSubject> pages,
      WorkspaceContent content,
      PlaceNames names,
      LinkResolver resolver,
      Optional<Backlinks> backlinks,
      int limit) {
    Map<Path, List<FoundLink>> links = new HashMap<>();
    Set<Place> known = new HashSet<>();
    List<LinkedFrom.Row> to = new ArrayList<>();
    Set<Backlink> from = new HashSet<>();
    List<Backlink> inOrder = new ArrayList<>();
    for (PageSubject page : pages) {
      Optional<FileOutline> outline = content.outline(page.file());
      if (outline.isEmpty()
          || page.ofEntry().filter(one -> !isIn(one, outline.get())).isPresent()) {
        continue;
      }
      for (FoundLink link : links.computeIfAbsent(page.file(), _ -> FoundLink.all(outline.get()))) {
        if (to.size() < limit
            && page.ofEntry()
                .map(entry -> entry.entry().span().contains(link.link().span()))
                .orElse(true)
            && resolver.resolve(link) instanceof Found found
            && !isInside(pages, found.file(), found.entry())
            && known.add(new Place(found.file(), found.entry()))) {
          to.add(
              new LinkedFrom.Row(
                  found.file(),
                  found.entry(),
                  names.name(found.file(), found.entry()),
                  PlaceNames.place(found.file(), found.entry(), content),
                  "",
                  1));
        }
      }
      backlinks
          .map(all ->
              switch (page) {
                case PageSubject.OfEntry(EntryInfo entry) -> all.to(entry);
                case PageSubject.OfFile(Path path) -> all.to(path);
              })
          .orElse(List.of())
          .stream()
          .filter(link -> !isInside(pages, link.link().file(), link.link().entry()))
          .filter(from::add)
          .forEach(inOrder::add);
    }
    return new LinkedPages(to, LinkedFrom.of(inOrder, content, names, limit));
  }

  private static boolean isIn(EntryInfo entry, FileOutline outline) {
    return entry.file() == outline.file();
  }

  private static boolean isInside(List<PageSubject> pages, Path file, Optional<EntryInfo> entry) {
    return pages.stream()
        .filter(page -> page.file().equals(file))
        .anyMatch(page ->
            page.ofEntry()
                .map(own ->
                    entry
                        .filter(one -> own.entry().span().contains(one.entry().span()))
                        .isPresent())
                .orElse(true));
  }

  /** Both together, each place once. */
  List<LinkedFrom.Row> all() {
    Set<Place> known = new HashSet<>();
    List<LinkedFrom.Row> all = new ArrayList<>(to);
    all.addAll(from.rows());
    return all.stream().filter(row -> known.add(new Place(row.file(), row.entry()))).toList();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkedPages[to=" + to.size() + ", from=" + from.total() + "]";
  }
}
