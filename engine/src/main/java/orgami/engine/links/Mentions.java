package orgami.engine.links;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.Notes;
import orgami.orgcore.inline.Emphasis;
import orgami.orgcore.inline.Entity;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.inline.Macro;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.inline.Target;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Node;

/**
 * The places of a workspace that hold the title of an entry or of a file without being a link to
 * it. Immutable, and a pure function of the index.
 *
 * <p>The title of an entry is looked for without its keyword, priority, tags and statistics
 * cookies, with what is shown of its links; that of a file is what {@link Notes#title} says. {@link
 * TitleWords} tells what is alike. A place counts only where Org sees a link, once it is written
 * there: in titles, paragraphs, terms and cells, and so in no block of code or example, no
 * property, no planning line and no keyword line; nor in a link, a verbatim text or code, or any
 * other object that a link would break, nor in what {@link UnreadPlaces} finds: formulas, code in a
 * line, citations. What the entry holds, with its children, does not count, nor does the file
 * itself for a file.
 *
 * <p>Every file is read: not for the thread of the interface. Files that do not have the words cost
 * one pass over their text.
 *
 * @param first the first ones, in the order of the paths of the files, then of the text
 * @param total how many there are; no more than {@link #COUNTED} are counted
 */
public record Mentions(List<Mention> first, int total) {
  /** The search ends here: a title that is a common word is no help. */
  public static final int COUNTED = 1_000;

  public static final Mentions NONE = new Mentions(List.of(), 0);

  public Mentions {
    first = List.copyOf(first);
  }

  /** Whether there may be more than {@link #total}. */
  public boolean isCut() {
    return total == COUNTED;
  }

  /**
   * Looks for the title of an entry.
   *
   * @param entry one of the index
   * @param limit how many are kept
   * @param dropped asked between two files; what is returned after it said yes means nothing
   */
  public static Mentions of(
      WorkspaceIndex index, EntryInfo entry, int limit, BooleanSupplier dropped) {
    return search(
        index,
        FileTargets.withoutCookies(LinkWriter.description(entry)),
        entry.file().document().source(),
        entry.entry().span(),
        limit,
        dropped);
  }

  /** Looks for the title of a file of the index, as {@link #of} does for that of an entry. */
  public static Mentions of(
      WorkspaceIndex index, FileOutline file, int limit, BooleanSupplier dropped) {
    SourceText source = file.file().document().source();
    return search(index, Notes.title(file), source, new Span(0, source.length()), limit, dropped);
  }

  /**
   * @param own the text of the file that has the title
   * @param left the part of that text that does not count
   */
  private static Mentions search(
      WorkspaceIndex index,
      String title,
      SourceText own,
      Span left,
      int limit,
      BooleanSupplier dropped) {
    Optional<TitleWords> words = TitleWords.of(title);
    if (words.isEmpty()) {
      return NONE;
    }
    List<Mention> first = new ArrayList<>();
    int total = 0;
    for (FileIndex file : index.files()) {
      if (dropped.getAsBoolean()) {
        return NONE;
      }
      SourceText source = file.outline().file().document().source();
      List<Span> places = words.get().in(source.text());
      if (source == own) {
        places.removeIf(place -> place.start() < left.end() && left.start() < place.end());
      }
      if (places.isEmpty()) {
        continue;
      }
      InFile found = new InFile(file.outline(), places, COUNTED - total);
      found.collect();
      total += found.mentions.size();
      found.mentions.stream().limit(limit - first.size()).forEach(first::add);
      if (total == COUNTED) {
        break;
      }
    }
    return new Mentions(first, total);
  }

  /** Keeps the places of one file that are mentions. */
  private static final class InFile {
    private final FileOutline outline;
    private final SourceText source;
    private final List<Span> places;
    private final int limit;
    private final List<Mention> mentions = new ArrayList<>();

    InFile(FileOutline outline, List<Span> places, int limit) {
      this.outline = outline;
      this.source = outline.file().document().source();
      this.places = places;
      this.limit = limit;
    }

    void collect() {
      outline
          .file()
          .document()
          .zerothSection()
          .filter(section -> has(section.span()))
          .ifPresent(section -> addBody(Optional.empty(), section));
      for (EntryInfo entry : outline.entries()) {
        if (mentions.size() >= limit) {
          return;
        }
        if (!has(entry.entry().ownSpan())) {
          continue;
        }
        Optional<EntryInfo> holder = Optional.of(entry);
        entry
            .entry()
            .headline()
            .title()
            .ifPresent(title -> add(holder, title, true, UnreadPlaces.ofTitle(source, title)));
        entry
            .entry()
            .section()
            .filter(section -> has(section.span()))
            .ifPresent(section -> addBody(holder, section));
      }
    }

    private void addBody(Optional<EntryInfo> holder, Node body) {
      UnreadPlaces unread = UnreadPlaces.ofBody(source, body);
      ObjectTexts.of(body).forEach(text -> add(holder, text, false, unread));
    }

    /** Returns the index of the first place that starts at an offset or after it. */
    private int from(int offset) {
      int low = 0;
      int high = places.size();
      while (low < high) {
        int middle = (low + high) >>> 1;
        if (places.get(middle).start() < offset) {
          low = middle + 1;
        } else {
          high = middle;
        }
      }
      return low;
    }

    private boolean has(Span span) {
      int at = from(span.start());
      return at < places.size() && places.get(at).start() < span.end();
    }

    private void add(Optional<EntryInfo> holder, Span text, boolean title, UnreadPlaces unread) {
      if (!has(text)) {
        return;
      }
      List<InlineObject> objects = InlineParser.all(source, text);
      int end = text.start();
      for (int i = from(text.start()); i < places.size() && mentions.size() < limit; i++) {
        Span place = places.get(i);
        if (place.start() >= text.end()) {
          break;
        }
        if (place.start() >= end
            && place.end() <= text.end()
            && unread.leave(place)
            && !followsMark(place, text, unread)
            && objects.stream().allMatch(object -> leaves(object, place))) {
          mentions.add(new Mention(outline, holder, place, title ? text : lines(place)));
          end = place.end();
        }
      }
    }

    /**
     * Returns whether the words follow, without a blank, what the brackets of a link would change:
     * a backslash, which would open a formula, a dollar, which could end one there, a bracket,
     * whose link could go on with them, or a call, which may have a header there.
     */
    private boolean followsMark(Span place, Span text, UnreadPlaces unread) {
      if (place.start() == text.start()) {
        return false;
      }
      return "\\$]".indexOf(source.charAt(place.start() - 1)) >= 0
          || !unread.leave(new Span(place.start() - 1, place.end()));
    }

    /** Returns whether an object stays what it is if the words are made a link. */
    private static boolean leaves(InlineObject object, Span place) {
      Span span = object.span();
      if (place.end() <= span.start() || span.end() <= place.start()) {
        return true;
      }
      boolean inside =
          !(object instanceof Link || object instanceof Target)
              && object
                  .contents()
                  .filter(text -> text.start() <= place.start() && place.end() <= text.end())
                  .isPresent();
      // What the description of a link may hold.
      boolean around =
          place.start() <= span.start()
              && span.end() <= place.end()
              && (object instanceof Emphasis
                  || object instanceof Entity
                  || object instanceof Macro
                  || object instanceof StatisticsCookie);
      return inside || around;
    }

    private Span lines(Span place) {
      int first = source.positionAt(place.start()).line();
      int last = source.positionAt(place.end() - 1).line();
      return new Span(source.lineStart(first), source.lineContentEnd(last));
    }
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Mentions[total=" + total + "]";
  }
}
