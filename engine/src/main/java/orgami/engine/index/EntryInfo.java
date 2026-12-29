package orgami.engine.index;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.PriorityRange;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * What an entry means under the settings of its file (plan/ORG-FORMAT.md §9). Immutable; {@link
 * FileOutline} makes it.
 */
public final class EntryInfo {
  private final OrgFile file;
  private final Entry entry;
  private final Optional<EntryInfo> parent;
  private final Optional<String> keyword;
  private final Optional<Integer> priority;

  EntryInfo(OrgFile file, Entry entry, Optional<EntryInfo> parent) {
    this.file = file;
    this.entry = entry;
    this.parent = parent;
    SourceText source = file.document().source();
    this.keyword = entry.headline().keyword().map(source::text);
    this.priority =
        entry
            .headline()
            .priority()
            .map(cookie -> new Span(cookie.start() + 2, cookie.end() - 1))
            .map(source::text)
            .map(PriorityRange::read);
  }

  /** What a task keyword says of its task. */
  public enum State {
    ACTIVE,
    DONE
  }

  public OrgFile file() {
    return file;
  }

  public Entry entry() {
    return entry;
  }

  /** Returns the entry that directly contains this one. */
  public Optional<EntryInfo> parent() {
    return parent;
  }

  /** Returns the line of the headline in the file, from 0. */
  public int line() {
    return file.document().source().positionAt(entry.span().start()).line();
  }

  /** Returns the title as written, empty if there is none. */
  public String title() {
    return entry.headline().title().map(file.document().source()::text).orElse("");
  }

  /** Returns the titles of the entries that contain this one, the outermost first. */
  public List<String> outlinePath() {
    List<String> titles = new ArrayList<>();
    for (Optional<EntryInfo> at = parent; at.isPresent(); at = at.get().parent) {
      titles.add(at.get().title());
    }
    return Collections.unmodifiableList(titles.reversed());
  }

  public Optional<String> keyword() {
    return keyword;
  }

  /** Returns whether the entry is open or done; nothing for an entry that is not a task. */
  public Optional<State> state() {
    return keyword.map(word -> file.settings().keywords().isDone(word) ? State.DONE : State.ACTIVE);
  }

  /** Returns the priority of the cookie as a number of Org; see {@link PriorityRange}. */
  public Optional<Integer> priority() {
    return priority;
  }

  /**
   * Returns the number by which Org sorts entries, the highest first. An entry without cookie has
   * the default priority of the file, whatever its parent has.
   */
  public long prioritySortValue() {
    PriorityRange range = file.settings().priorities();
    return range.sortValue(priority.orElse(range.standard()));
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "EntryInfo[span=" + entry.span() + "]";
  }
}
