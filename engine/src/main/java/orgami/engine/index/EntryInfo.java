package orgami.engine.index;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.PriorityRange;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * What an entry means under the settings of its file (plan/ORG-FORMAT.md §9). Immutable; {@link
 * FileOutline} makes it.
 */
public final class EntryInfo {
  /** The tag by which Org archives a subtree in place. Letter case matters. */
  public static final String ARCHIVE_TAG = "ARCHIVE";

  /** The category that Org shows when {@code nil} removes it. */
  public static final String NO_CATEGORY = "???";

  private final FileContext context;
  private final Entry entry;
  private final Optional<EntryInfo> parent;
  private final Optional<String> keyword;
  private final Optional<Integer> priority;
  private final List<String> ownTags;
  private final List<String> inheritedTags;
  private final boolean archived;
  private final boolean commented;
  private final LocalProperties properties;
  private final Optional<String> literalCategory;

  EntryInfo(FileContext context, Entry entry, Optional<EntryInfo> parent) {
    this.context = context;
    this.entry = entry;
    this.parent = parent;
    SourceText source = source();
    this.keyword = entry.headline().keyword().map(source::text);
    this.priority =
        entry
            .headline()
            .priority()
            .map(cookie -> new Span(cookie.start() + 2, cookie.end() - 1))
            .map(source::text)
            .map(PriorityRange::read);

    List<String> written = entry.headline().tagNames(source);
    if (context.settings().tags().inherit()) {
      this.ownTags = lastOfEach(written);
      this.inheritedTags =
          without(
              ownTags,
              parent
                  .map(EntryInfo::tagsForChildren)
                  .orElseGet(
                      () -> lastOfEach(context.inheritable(context.settings().tags().fileTags()))));
    } else {
      this.ownTags = written;
      this.inheritedTags = List.of();
    }
    this.archived = written.contains(ARCHIVE_TAG) || parent.filter(EntryInfo::archived).isPresent();
    this.commented =
        entry.headline().commented() || parent.filter(EntryInfo::commented).isPresent();

    this.properties = LocalProperties.of(entry.propertyDrawer(), source);
    this.literalCategory =
        properties.literal(
            FileContext.CATEGORY,
            parent
                .map(above -> above.literalCategory)
                .orElseGet(() -> context.literal(FileContext.CATEGORY)));
  }

  /** What a task keyword says of its task. */
  public enum State {
    ACTIVE,
    DONE
  }

  public OrgFile file() {
    return context.file();
  }

  public Entry entry() {
    return entry;
  }

  /** Returns the entry that directly contains this one. */
  public Optional<EntryInfo> parent() {
    return parent;
  }

  /**
   * Returns the level as Org counts it in searches: the number of stars, or 1, 2, 3 in a file that
   * has odd levels only ({@code org-reduced-level}).
   */
  public int level() {
    return context.settings().oddLevels() ? entry.level() / 2 + 1 : entry.level();
  }

  /** Returns the line of the headline in the file, from 0. */
  public int line() {
    return source().positionAt(entry.span().start()).line();
  }

  /** Returns the title as written, empty if there is none. */
  public String title() {
    return entry.headline().title().map(source()::text).orElse("");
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
    return keyword.map(
        word -> context.settings().keywords().isDone(word) ? State.DONE : State.ACTIVE);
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
    PriorityRange range = context.settings().priorities();
    return range.sortValue(priority.orElse(range.standard()));
  }

  /**
   * Returns the tags of the headline, in order. A tag written twice is there once, unless tags are
   * not inherited: Org then leaves the group as it is.
   */
  public List<String> ownTags() {
    return ownTags;
  }

  /**
   * Returns the tags that the entry has from the file, then from its ancestors, the outermost
   * first. A tag that several of them have is at the place of the nearest one; one that the entry
   * has itself is not there.
   */
  public List<String> inheritedTags() {
    return inheritedTags;
  }

  /** Returns the inherited tags, then its own. */
  public List<String> tags() {
    return joined(inheritedTags, ownTags);
  }

  /**
   * Returns whether this entry or one that contains it has the tag {@link #ARCHIVE_TAG}, whatever
   * the settings of inheritance. The tags of the file do not count here; see {@link #hidden}.
   */
  public boolean archived() {
    return archived;
  }

  /** Returns whether this entry or one that contains it is commented out. */
  public boolean commented() {
    return commented;
  }

  /**
   * Returns whether lists and the agenda leave the entry out: it is archived or commented, or the
   * whole file is archived by {@code #+FILETAGS:} (oracle {@code agenda/hidden-by-file-tag.org}).
   */
  public boolean hidden() {
    return archived || commented || context.settings().tags().fileTags().contains(ARCHIVE_TAG);
  }

  /**
   * Returns the category: the nearest {@code :CATEGORY:} property, else that of the file. {@code
   * :CATEGORY+:} adds to it.
   */
  public String category() {
    return LocalProperties.meaning(literalCategory).orElse(NO_CATEGORY);
  }

  /** Returns the names of the properties of the drawer, in upper case, in text order. */
  public Set<String> propertyKeys() {
    return properties.keys();
  }

  /**
   * Returns the value of a property, inherited if the preferences say so. The value {@code nil} is
   * no value, and hides the one of an ancestor. Letter case does not matter in the name.
   *
   * <p>The category is always inherited; {@link #category} gives it.
   */
  public Optional<PropertyValue> property(String name) {
    return context.settings().isInherited(name) ? inheritedProperty(name) : ownProperty(name);
  }

  /** Returns the value of a property of the drawer of this entry. */
  public Optional<PropertyValue> ownProperty(String name) {
    return properties
        .value(Settings.propertyKey(name))
        .map(value -> new PropertyValue(value, Optional.of(this)));
  }

  /**
   * Returns where the value of a property is in the drawer of this entry; its whole line if the
   * value is empty. Of several lines, it is the last {@code :KEY:}, else the first {@code :KEY+:}.
   */
  public Optional<Span> propertyPlace(String name) {
    return properties.place(Settings.propertyKey(name));
  }

  /** Returns the value of a property with inheritance, whatever the preferences say. */
  public Optional<PropertyValue> inheritedProperty(String name) {
    String key = Settings.propertyKey(name);
    List<EntryInfo> below = new ArrayList<>();
    Optional<EntryInfo> holder = Optional.of(this);
    while (holder.isPresent() && !holder.get().properties.hasBase(key)) {
      below.add(holder.get());
      holder = holder.get().parent;
    }
    Optional<String> literal =
        holder.isPresent()
            ? holder.get().properties.literal(key, Optional.empty())
            : context.literal(key);
    for (EntryInfo entry : below.reversed()) {
      literal = entry.properties.literal(key, literal);
    }
    Optional<EntryInfo> found = holder;
    return LocalProperties.meaning(literal).map(value -> new PropertyValue(value, found));
  }

  private SourceText source() {
    return context.file().document().source();
  }

  private List<String> tagsForChildren() {
    return joined(inheritedTags, context.inheritable(ownTags));
  }

  /** Keeps the last of equal tags, as Org does. */
  private static List<String> lastOfEach(List<String> tags) {
    Set<String> seen = new HashSet<>();
    List<String> kept = tags.reversed().stream().filter(seen::add).toList();
    return kept.size() == tags.size() ? tags : List.copyOf(kept.reversed());
  }

  private static List<String> without(List<String> removed, List<String> tags) {
    return tags.stream().noneMatch(removed::contains)
        ? tags
        : tags.stream().filter(tag -> !removed.contains(tag)).toList();
  }

  /** Entries without tags of their own share the list of their parent. */
  private static List<String> joined(List<String> first, List<String> second) {
    if (first.isEmpty() || second.isEmpty()) {
      return first.isEmpty() ? second : first;
    }
    List<String> all = new ArrayList<>(first);
    all.addAll(second);
    return Collections.unmodifiableList(all);
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "EntryInfo[span=" + entry.span() + "]";
  }
}
