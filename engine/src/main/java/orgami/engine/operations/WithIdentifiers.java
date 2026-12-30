package orgami.engine.operations;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * A change, and the identifiers that the preference {@code ids.ensure} gives with it: one write.
 * The file has the bytes that the change and then {@code org-id-get-create} on each of those
 * entries leave (oracle {@code id-after-*}).
 *
 * <p>The change decides alone whether anything is written, and what is asked or refused: if it
 * changes nothing, no identifier is given, and an identifier that cannot be given keeps nothing
 * from being written. An entry that has one keeps it; {@code nil} is left alone.
 *
 * @param change gives the whole its name and its reach
 * @param ids new identifiers, as {@link EnsureId} wants them; those that are left over are not used
 */
public record WithIdentifiers(Operation change, Scope scope, List<String> ids)
    implements Operation {
  /** Which entries get one. */
  public enum Scope {
    /** The entry of the situation. */
    ENTRY,
    /** The headings that were not there before, as far as that is certain. */
    NEW_HEADINGS,
    /** Every entry whose own text is another one now, new headings included. */
    CHANGED_ENTRIES
  }

  private static final Pattern BLANK_END = Pattern.compile("(?:\\r?\\n[ \\t]*+)++\\z");

  /** Beyond this, two versions of a text are not compared heading by heading. */
  private static final long MAX_COMPARED = 4_000_000;

  public WithIdentifiers {
    Objects.requireNonNull(change);
    Objects.requireNonNull(scope);
    ids = List.copyOf(ids);
  }

  @Override
  public String name() {
    return change.name();
  }

  @Override
  public Reach reach() {
    return change.reach();
  }

  @Override
  public Outcome plan(Situation situation) {
    Outcome outcome = change.plan(situation);
    if (!(outcome instanceof Outcome.Planned)) {
      return outcome;
    }
    PlanSequence sequence = new PlanSequence(situation);
    sequence.add(outcome, 0);
    Document document = sequence.document();
    Set<Integer> wanted =
        switch (scope) {
          case ENTRY -> Set.of(situation.target());
          case NEW_HEADINGS -> newHeadings(situation.file(), document);
          case CHANGED_ENTRIES -> changed(situation.file().document(), document);
        };
    List<Entry> entries = document.allEntries();
    Outcome given =
        EnsureIds.plan(
            sequence.whole(),
            entry ->
                wanted.contains(entry)
                    && !Identifiers.hasText(document, entries.get(entry).propertyDrawer()),
            ids);
    if (!(given instanceof Outcome.Planned)) {
      return outcome;
    }
    sequence.add(given, 0);
    return sequence.build();
  }

  // --- What is new -----------------------------------------------------------

  /** Returns the own text of each entry, without its last blank lines. */
  private static List<String> texts(Document document) {
    return document.allEntries().stream()
        .map(entry -> BLANK_END.matcher(document.source().text(entry.ownSpan())).replaceFirst(""))
        .toList();
  }

  /** Compares the texts wherever they are: an entry that was only moved is what it was. */
  private static Set<Integer> changed(Document before, Document after) {
    Map<String, Integer> known = new HashMap<>();
    texts(before).forEach(text -> known.merge(text, 1, Integer::sum));
    List<String> texts = texts(after);
    Set<Integer> changed = new HashSet<>();
    for (int i = 0; i < texts.size(); i++) {
      if (known.merge(texts.get(i), -1, Integer::sum) < 0) {
        changed.add(i);
      }
    }
    return changed;
  }

  /**
   * Returns the headings that a text did not have. A heading is known by its title, or by the text
   * below it, wherever it is now. One that is not may be a known one that was renamed: it is new
   * for certain only if no heading has gone from between its known neighbours.
   */
  private static Set<Integer> newHeadings(OrgFile file, Document after) {
    List<String> old = titles(file.document());
    List<String> now = titles(after);
    int head = 0;
    while (head < Math.min(old.size(), now.size()) && old.get(head).equals(now.get(head))) {
      head++;
    }
    int oldEnd = old.size();
    int nowEnd = now.size();
    while (oldEnd > head && nowEnd > head && old.get(oldEnd - 1).equals(now.get(nowEnd - 1))) {
      oldEnd--;
      nowEnd--;
    }
    if ((long) (oldEnd - head) * (nowEnd - head) > MAX_COMPARED) {
      return Set.of();
    }
    List<Gap> gaps = gaps(old.subList(head, oldEnd), now.subList(head, nowEnd), head);
    List<String> oldBodies = bodies(file.document());
    List<String> nowBodies = bodies(after);
    match(gaps, old, now);
    match(gaps, oldBodies, nowBodies);
    Set<Integer> found = new HashSet<>();
    gaps.stream().filter(gap -> gap.gone().isEmpty()).forEach(gap -> found.addAll(gap.come()));
    return found;
  }

  /**
   * The headings between two that are known.
   *
   * @param gone places in the old text, removed once the heading is found elsewhere
   * @param come places in the new text, removed likewise
   */
  private record Gap(List<Integer> gone, List<Integer> come) {
    Gap() {
      this(new ArrayList<>(), new ArrayList<>());
    }
  }

  /**
   * Pairs as many equal titles as can be without crossing, and returns what is between the pairs.
   *
   * @param offset the place of the first ones in their texts
   */
  private static List<Gap> gaps(List<String> old, List<String> now, int offset) {
    int[][] common = new int[old.size() + 1][now.size() + 1];
    for (int i = old.size() - 1; i >= 0; i--) {
      for (int j = now.size() - 1; j >= 0; j--) {
        common[i][j] =
            old.get(i).equals(now.get(j))
                ? common[i + 1][j + 1] + 1
                : Math.max(common[i + 1][j], common[i][j + 1]);
      }
    }
    List<Gap> gaps = new ArrayList<>();
    Gap gap = new Gap();
    int i = 0;
    int j = 0;
    while (i < old.size() || j < now.size()) {
      if (i < old.size() && j < now.size() && old.get(i).equals(now.get(j))) {
        gaps.add(gap);
        gap = new Gap();
        i++;
        j++;
      } else if (j == now.size() || i < old.size() && common[i + 1][j] >= common[i][j + 1]) {
        gap.gone().add(offset + i++);
      } else {
        gap.come().add(offset + j++);
      }
    }
    gaps.add(gap);
    return gaps;
  }

  /** Takes out the headings of the gaps that are the same in both texts, each once. */
  private static void match(List<Gap> gaps, List<String> old, List<String> now) {
    for (Gap from : gaps) {
      from.gone()
          .removeIf(place -> {
            String text = old.get(place);
            return !text.isBlank()
                && gaps.stream().anyMatch(gap -> removeOne(gap.come(), text, now));
          });
    }
  }

  private static boolean removeOne(List<Integer> places, String text, List<String> texts) {
    for (int i = 0; i < places.size(); i++) {
      if (texts.get(places.get(i)).equals(text)) {
        places.remove(i);
        return true;
      }
    }
    return false;
  }

  private static List<String> titles(Document document) {
    return DocumentOutline.of(document).entries().stream().map(EntryOutline::title).toList();
  }

  /** Returns the text below each headline, without blank lines around it. */
  private static List<String> bodies(Document document) {
    return document.allEntries().stream()
        .map(entry -> {
          String text = document.source().text(entry.ownSpan());
          int line = text.indexOf('\n');
          return line < 0 ? "" : text.substring(line + 1).strip();
        })
        .toList();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "WithIdentifiers[" + name() + ", " + scope + ", ids=" + ids.size() + "]";
  }
}
