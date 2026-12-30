package orgami.app.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.BodyLine;
import orgami.app.model.ListItem.Branch;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.FileText;
import orgami.app.model.ListItem.Notice;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.StartupPreferences.Folding;

/**
 * The hierarchy of one file with the lines that show it, whatever is folded. Immutable.
 *
 * <p>What is unfolded is a {@link BitSet} beside it, with a bit for each entry in the order of the
 * file. An entry without children has its bit too: it applies as soon as it has one. Making the
 * list of what is in sight only picks lines that exist already, so that folding is immediate.
 */
public final class Outline {
  public static final Outline EMPTY = new Outline();

  /** Enough to recognise a note. */
  private static final int BODY_LINES = 3;

  /** The text before the first headline has no title that says what it is about. */
  private static final int FILE_LINES = 8;

  private static final String VISIBILITY = "VISIBILITY";

  private final Optional<FileOutline> file;

  /** What is above the entries: the text of the file itself, or that there is nothing. */
  private final List<ListItem> top;

  private final List<EntryInfo> entries;
  private final List<EntryRow> closed;
  private final List<EntryRow> open;
  private final List<List<BodyLine>> bodies;

  private final int matches;

  /** For each entry, the one it is in, or -1. */
  private final int[] parents;

  /** For each entry, the first one after it that is not in it. */
  private final int[] ends;

  private final Map<EntryInfo, Integer> places = new IdentityHashMap<>();

  /** Every line: the columns do not move when something is folded. */
  private final AgendaList all;

  private Outline() {
    file = Optional.empty();
    top = List.of();
    entries = List.of();
    closed = List.of();
    open = List.of();
    bodies = List.of();
    matches = 0;
    parents = new int[0];
    ends = new int[0];
    all = AgendaList.EMPTY;
  }

  private Outline(FileOutline file, ViewRows rows, Messages messages, boolean withBodies) {
    this.file = Optional.of(file);
    entries = file.entries();
    matches = entries.size();
    int size = entries.size();
    parents = new int[size];
    ends = new int[size];
    int[] depths = new int[size];
    int[] childCounts = new int[size];
    arrange(depths, childCounts);

    closed = new ArrayList<>(size);
    open = new ArrayList<>(size);
    bodies = new ArrayList<>(size);
    for (int i = 0; i < size; i++) {
      EntryInfo entry = entries.get(i);
      if (childCounts[i] == 0) {
        EntryRow leaf =
            rows.outlined(entry, branch(depths[i], Branch.State.LEAF, 0, false, messages));
        closed.add(leaf);
        open.add(leaf);
      } else {
        EntryRow row =
            rows.outlined(
                entry, branch(depths[i], Branch.State.CLOSED, childCounts[i], false, messages));
        closed.add(row);
        open.add(row.at(branch(depths[i], Branch.State.OPEN, childCounts[i], false, messages)));
      }
      int depth = depths[i];
      bodies.add(
          withBodies
              ? entry.entry().section().stream()
                  .flatMap(section ->
                      BodyText.lines(
                          file.file().document().source(), section.elements(), BODY_LINES)
                          .stream())
                  .map(line -> new BodyLine(depth, line))
                  .toList()
              : List.of());
    }

    top = new ArrayList<>();
    List<List<TitleRun>> own =
        file.file().document().zerothSection().stream()
            .flatMap(section ->
                BodyText.lines(file.file().document().source(), section.elements(), FILE_LINES)
                    .stream())
            .toList();
    if (!own.isEmpty()) {
      top.add(new FileText(messages.text("outline.file-text")));
      own.forEach(line -> top.add(new BodyLine(0, line)));
    }
    if (entries.isEmpty()) {
      top.add(new Notice(0, Notice.Kind.EMPTY, messages.text("outline.empty")));
    }
    all = new AgendaList(lines(everything()));
  }

  /** Makes the outline of some entries of another one, which has what they are in as well. */
  private Outline(Outline whole, List<EntryInfo> kept, Set<EntryInfo> found, Messages messages) {
    file = whole.file;
    entries = kept;
    matches = found.size();
    int size = kept.size();
    parents = new int[size];
    ends = new int[size];
    int[] depths = new int[size];
    int[] childCounts = new int[size];
    arrange(depths, childCounts);
    closed = new ArrayList<>(size);
    open = new ArrayList<>(size);
    bodies = new ArrayList<>(size);
    for (int i = 0; i < size; i++) {
      int place = whole.places.get(kept.get(i));
      EntryRow row = whole.closed.get(place);
      boolean context = !found.contains(kept.get(i));
      Branch.State folded = childCounts[i] == 0 ? Branch.State.LEAF : Branch.State.CLOSED;
      Branch.State unfolded = childCounts[i] == 0 ? Branch.State.LEAF : Branch.State.OPEN;
      closed.add(row.at(branch(depths[i], folded, childCounts[i], context, messages)));
      open.add(row.at(branch(depths[i], unfolded, childCounts[i], context, messages)));
      bodies.add(context ? List.of() : whole.bodies.get(place));
    }
    top =
        kept.isEmpty()
            ? List.of(new Notice(0, Notice.Kind.EMPTY, messages.text("outline.filter.empty")))
            : List.of();
    // The columns stay where they are.
    all = whole.all;
  }

  /** Finds the hierarchy of the entries. */
  private void arrange(int[] depths, int[] childCounts) {
    int size = entries.size();
    for (int i = 0; i < size; i++) {
      places.put(entries.get(i), i);
      parents[i] = entries.get(i).parent().map(places::get).orElse(-1);
      if (parents[i] >= 0) {
        depths[i] = depths[parents[i]] + 1;
        childCounts[parents[i]]++;
      }
    }
    Arrays.fill(ends, size);
    int[] lastAt = new int[size + 1];
    Arrays.fill(lastAt, -1);
    for (int i = 0; i < size; i++) {
      // An entry ends the ones before it that are as deep or deeper.
      for (int depth = depths[i]; depth < lastAt.length && lastAt[depth] >= 0; depth++) {
        ends[lastAt[depth]] = i;
        lastAt[depth] = -1;
      }
      lastAt[depths[i]] = i;
    }
  }

  /**
   * Returns the entries that a query finds, with those that they are in: what a list of the entries
   * of this file for the same query has, so without archived and commented entries. An entry that
   * is there only for others is marked so. Not on the JavaFX Application Thread: texts are read
   * here.
   *
   * @param query the condition of the query
   */
  public Outline filtered(Predicate<EntryInfo> query, Messages messages) {
    Background.requireBackground();
    Set<EntryInfo> found = Collections.newSetFromMap(new IdentityHashMap<>());
    BitSet kept = new BitSet();
    for (int i = 0; i < size(); i++) {
      if (!entries.get(i).hidden() && query.test(entries.get(i))) {
        found.add(entries.get(i));
        for (int place = i; place >= 0 && !kept.get(place); place = parents[place]) {
          kept.set(place);
        }
      }
    }
    return new Outline(
        this, kept.stream().<EntryInfo>mapToObj(entries::get).toList(), found, messages);
  }

  /** Returns how many entries the filter has found, or how many there are without a filter. */
  public int matches() {
    return matches;
  }

  /** Returns whether an entry has a row, in sight or folded. */
  public boolean contains(EntryInfo entry) {
    return places.containsKey(entry);
  }

  /**
   * Makes the outline of a file. Not on the JavaFX Application Thread: titles are parsed here.
   *
   * @param bodies whether the first lines of the text of each entry are shown under it
   */
  public static Outline of(FileOutline file, ViewRows rows, Messages messages, boolean bodies) {
    Background.requireBackground();
    return new Outline(file, rows, messages, bodies);
  }

  private static Branch branch(
      int depth, Branch.State state, int children, boolean context, Messages messages) {
    String level = messages.text("outline.level", messages.whole(depth + 1L));
    String folding =
        switch (state) {
          case LEAF -> level;
          case CLOSED ->
              level
                  + ", "
                  + messages.text("outline.closed", messages.count("count.entries", children));
          case OPEN -> level + ", " + messages.text("outline.open");
        };
    return new Branch(
        depth,
        state,
        context,
        context ? folding + ", " + messages.text("outline.context") : folding);
  }

  public Optional<FileOutline> file() {
    return file;
  }

  /** Returns the entry whose own text has a place; nothing before the first headline. */
  public Optional<EntryInfo> entryAt(int offset) {
    return file.flatMap(known -> Findings.entryAt(known, offset));
  }

  public int size() {
    return entries.size();
  }

  // --- What is unfolded ------------------------------------------------------

  /**
   * Returns what Org shows when it opens the file: what {@code #+STARTUP:} or the preferences say,
   * then the {@code VISIBILITY} property of some entries; archived entries are folded. As in Org,
   * {@code showeverything} ignores the last two. Levels are numbers of stars.
   *
   * <p>Compared with Org 9.8.7. An entry shows all its children or none, so two rare cases differ:
   * among children of unequal levels Org may show only the shallower ones, and it shows an entry
   * whose own {@code VISIBILITY} is {@code all} even inside a folded one.
   */
  public BitSet initial() {
    BitSet unfolded = new BitSet();
    if (file.isEmpty()) {
      return unfolded;
    }
    Folding folding = file.get().file().settings().folded();
    int levels =
        switch (folding) {
          case FOLD -> 1;
          case TWO_LEVELS -> 2;
          case THREE_LEVELS -> 3;
          case FOUR_LEVELS -> 4;
          case FIVE_LEVELS -> 5;
          // Texts are another matter: see the body preview.
          case CONTENT, NO_FOLD, SHOW_EVERYTHING -> Integer.MAX_VALUE;
        };
    for (int i = 0; i < size(); i++) {
      int shallowest = entries.get(i).entry().level() + 1;
      if (ends[i] > i + 1) {
        shallowest =
            entries.get(i).entry().entries().stream()
                .mapToInt(child -> child.level())
                .min()
                .orElseThrow();
      }
      unfolded.set(i, shallowest <= levels);
    }
    if (folding != Folding.SHOW_EVERYTHING) {
      for (int i = 0; i < size(); i++) {
        Optional<PropertyValue> wanted = entries.get(i).ownProperty(VISIBILITY);
        if (wanted.isPresent()) {
          unfolded.clear(i, ends[i]);
          switch (wanted.get().text()) {
            case "children" -> unfolded.set(i);
            case "content", "all", "showall" -> unfolded.set(i, ends[i]);
            default -> {}
          }
        }
      }
      for (int i = 0; i < size(); i++) {
        if (entries.get(i).ownTags().contains(EntryInfo.ARCHIVE_TAG)) {
          unfolded.clear(i, ends[i]);
        }
      }
    }
    return unfolded;
  }

  public BitSet everything() {
    BitSet unfolded = new BitSet();
    unfolded.set(0, size());
    return unfolded;
  }

  /**
   * Finds the entries of the outline of an earlier state of the file. Not on the JavaFX Application
   * Thread.
   *
   * @return for each entry of the other one, its place here, or -1; neither has a filter
   */
  public int[] placesOf(Outline before) {
    Background.requireBackground();
    if (before.file.isEmpty() || file.isEmpty()) {
      return new int[0];
    }
    return EntryMatches.places(before.file.get().file().document(), file.get().file().document());
  }

  /** Returns what is unfolded here after it was so in the outline that the places are of. */
  public BitSet carried(BitSet before, int[] placesOf) {
    BitSet unfolded = initial();
    for (int i = 0; i < placesOf.length; i++) {
      if (placesOf[i] >= 0) {
        unfolded.set(placesOf[i], before.get(i));
      }
    }
    return unfolded;
  }

  /** Folds or unfolds an entry, with everything in it if asked to. */
  public BitSet with(BitSet unfolded, EntryInfo entry, boolean opened, boolean subtree) {
    BitSet changed = (BitSet) unfolded.clone();
    Integer place = places.get(entry);
    if (place != null) {
      changed.set(place, subtree ? ends[place] : place + 1, opened);
    }
    return changed;
  }

  /** Unfolds what an entry is in, so that it is in sight. */
  public BitSet revealing(BitSet unfolded, EntryInfo entry) {
    BitSet changed = (BitSet) unfolded.clone();
    Integer place = places.get(entry);
    if (place != null) {
      for (int i = parents[place]; i >= 0; i = parents[i]) {
        changed.set(i);
      }
    }
    return changed;
  }

  // --- What is in sight ------------------------------------------------------

  /** Returns the lines that are in sight. */
  public AgendaList shown(BitSet unfolded) {
    return new AgendaList(lines(unfolded), all);
  }

  private List<ListItem> lines(BitSet unfolded) {
    List<ListItem> lines = new ArrayList<>(top);
    int i = 0;
    while (i < entries.size()) {
      boolean isOpen = unfolded.get(i);
      lines.add(isOpen ? open.get(i) : closed.get(i));
      lines.addAll(bodies.get(i));
      i = isOpen ? i + 1 : ends[i];
    }
    return lines;
  }

  /** Returns the entry itself if it is in sight, else the closest one around it that is. */
  public EntryInfo inSight(BitSet unfolded, EntryInfo entry) {
    Integer place = places.get(entry);
    if (place == null) {
      return entry;
    }
    int found = place;
    for (int i = parents[place]; i >= 0; i = parents[i]) {
      if (!unfolded.get(i)) {
        found = i;
      }
    }
    return entries.get(found);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Outline[entries=" + entries.size() + "]";
  }
}
