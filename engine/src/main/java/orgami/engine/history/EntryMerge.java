package orgami.engine.history;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;

/**
 * Two texts that come from one ancestor, merged by entries: what one side alone changed is taken
 * from it, and only what both changed differently is a {@link Conflict}, for the user to choose.
 *
 * <p>For each entry three things are merged apart: its text without its stars, its place (the entry
 * above it, its turn, its stars), and the blank lines after it. So an entry that one side moved and
 * the other edited is no conflict. When both changed the blank lines alone, those of mine are
 * taken. The text before the first headline is an entry that has no place.
 *
 * <p>Invariants of a merged text:
 *
 * <ul>
 *   <li>It is made of slices of the three texts, in the order of mine; what theirs added or moved
 *       is after the same previous sibling, or first if it was first, after what mine put there;
 *       else at the end of the same parent; else at the end of the first level.
 *   <li>Two things only are not slices. A line that was the last of its text gets the end of line
 *       that it lacked, in the way of its file; so does the end of the whole, as in every write. An
 *       entry whose parent has another level than it had, or is gone, may get as many stars as its
 *       place needs, so that no entry comes to be in another one than on its side.
 *   <li>It is read as the entries that it was made of, no {@code ID} is in it twice that was not
 *       twice in one of the three texts, and its lines end alike if those of both sides did.
 *   <li>If one side is the ancestor, or both are the same, it is the other side to the character.
 * </ul>
 *
 * <p>Pure: the same texts and choices give the same result. Immutable.
 */
public final class EntryMerge {
  /** What to take for a conflict. */
  public enum Choice {
    MINE,
    THEIRS,
    /** Mine, and after it and all that is in it theirs, alone. */
    BOTH
  }

  /**
   * An entry in one of the three texts.
   *
   * @param entry its place in {@code Document.allEntries}, or {@link EntryPairs#TOP}
   * @param text its text without the entries in it
   */
  public record Version(int entry, Span text) {}

  /**
   * An entry that both sides changed differently. In a merge of whole files there is one conflict,
   * without versions.
   *
   * <p>When one side removed the entry, taking the other side also keeps the entries in it that
   * went with it, unless they are conflicts of their own.
   *
   * @param id its place in {@link EntryMerge#conflicts}, valid for this merge only
   * @param ancestor empty if both sides added the entry, with one {@code ID}
   * @param mine empty if my side removed it
   * @param theirs empty if their side removed it
   * @param text whether the choice decides the text, or whether there is an entry at all; else the
   *     text merges by itself
   * @param place whether the choice decides under which entry it is; else the place merges by
   *     itself
   * @param choices what may be chosen; {@code BOTH} not with an identifier, not before the first
   *     headline, and not when an entry was removed or is in two places
   */
  public record Conflict(
      int id,
      Optional<Version> ancestor,
      Optional<Version> mine,
      Optional<Version> theirs,
      boolean text,
      boolean place,
      Set<Choice> choices) {
    public Conflict {
      choices = Set.copyOf(choices);
    }
  }

  /** Why a merged text may not be written. */
  public enum Defect {
    /** Half of a character: the text has no bytes. */
    NOT_ENCODABLE,
    /** Lines would end in two ways in a file where they end in one. */
    LINE_ENDINGS,
    /** An identifier would be there twice. */
    SAME_IDENTIFIER,
    /** The text would not be read as the entries that it is made of. */
    STRUCTURE
  }

  /** What {@link #resolve} gives. */
  public sealed interface Resolution {}

  /** The merged text. */
  public record Resolved(String text) implements Resolution {
    /** Describes the size only. */
    @Override
    public String toString() {
      return "Resolved[length=" + text.length() + "]";
    }
  }

  /**
   * The whole file of one side, byte for byte: the caller has the bytes.
   *
   * @param side {@code MINE} or {@code THEIRS}
   */
  public record WholeFile(Choice side) implements Resolution {}

  /**
   * Some conflicts have no choice yet.
   *
   * @param conflicts their numbers, in order
   */
  public record MissingChoice(List<Integer> conflicts) implements Resolution {
    public MissingChoice {
      conflicts = List.copyOf(conflicts);
    }
  }

  /**
   * With these choices the text may not be written. Other choices may do; {@link EntryMerge#whole}
   * always does.
   */
  public record ContentRefused(Defect defect) implements Resolution {}

  private static final Conflict WHOLE =
      new Conflict(
          0,
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          true,
          false,
          EnumSet.of(Choice.MINE, Choice.THEIRS));

  private final List<Conflict> conflicts;
  private final int mergedByThemselves;
  private final Optional<Defect> defect;

  /** Empty for whole files. */
  private final Optional<MergeAssembly> assembly;

  /** The result if it is one of the sides. */
  private final Optional<String> known;

  private EntryMerge(
      List<Conflict> conflicts,
      int mergedByThemselves,
      Optional<Defect> defect,
      Optional<MergeAssembly> assembly,
      Optional<String> known) {
    this.conflicts = List.copyOf(conflicts);
    this.mergedByThemselves = mergedByThemselves;
    this.defect = defect;
    this.assembly = assembly;
    this.known = known;
  }

  /**
   * Merges three texts of one Org file, each read with its own settings. If there is nothing to
   * choose and the merged text may not be written, the merge is one of whole files ({@link
   * #wholeFileOnly}) and {@link #defect} says why.
   *
   * @param path the file that has the texts; it is not opened
   */
  public static EntryMerge of(
      String ancestor, String mine, String theirs, SettingsReader settings, Path path) {
    MergeAssembly assembly = assembly(ancestor, mine, theirs, settings, path);
    MergeTree tree = assembly.tree();
    Optional<String> known =
        mine.equals(ancestor)
            ? Optional.of(theirs)
            : theirs.equals(ancestor) || theirs.equals(mine) ? Optional.of(mine) : Optional.empty();
    if (known.isPresent()) {
      return new EntryMerge(
          List.of(), tree.mergedByThemselves(), Optional.empty(), Optional.of(assembly), known);
    }
    if (tree.conflicts().isEmpty()
        && assembly.assemble(Map.of()) instanceof ContentRefused(Defect why)) {
      return new EntryMerge(
          List.of(WHOLE), 0, Optional.of(why), Optional.empty(), Optional.empty());
    }
    return new EntryMerge(
        tree.conflicts(),
        tree.mergedByThemselves(),
        Optional.empty(),
        Optional.of(assembly),
        Optional.empty());
  }

  /** The merge without its short ways, for the tests. */
  static MergeAssembly assembly(
      String ancestor, String mine, String theirs, SettingsReader settings, Path path) {
    return new MergeAssembly(
        new MergeTree(
            read(ancestor, settings, path),
            read(mine, settings, path),
            read(theirs, settings, path)),
        text -> read(text, settings, path));
  }

  private static Document read(String text, SettingsReader settings, Path path) {
    return settings.read(path, SourceText.of(text)).document();
  }

  /** For a file that is not an Org file, or has no text: one side or the other. */
  public static EntryMerge whole() {
    return new EntryMerge(List.of(WHOLE), 0, Optional.empty(), Optional.empty(), Optional.empty());
  }

  /** Returns what is left to choose: in the order of mine, then what only theirs still has. */
  public List<Conflict> conflicts() {
    return conflicts;
  }

  /** Returns whether there is nothing to choose; {@code resolve(Map.of())} then gives the text. */
  public boolean clean() {
    return conflicts.isEmpty();
  }

  /** Returns whether the only choice is the whole file of one side. */
  public boolean wholeFileOnly() {
    return assembly.isEmpty();
  }

  /** Returns why a merge of texts became one of whole files. */
  public Optional<Defect> defect() {
    return defect;
  }

  /**
   * Returns how many entries have something from one side that the other did not touch, without a
   * question: added, removed, moved or edited. Blank lines after an entry do not count.
   */
  public int mergedByThemselves() {
    return mergedByThemselves;
  }

  /**
   * Makes the result.
   *
   * @param choices one for each conflict, by its number
   * @throws IllegalArgumentException if a choice is for no conflict, or is not offered
   */
  public Resolution resolve(Map<Integer, Choice> choices) {
    choices.forEach((id, choice) -> {
      if (id < 0 || id >= conflicts.size() || !conflicts.get(id).choices().contains(choice)) {
        throw new IllegalArgumentException("not offered: " + choice + " for conflict " + id);
      }
    });
    List<Integer> missing =
        conflicts.stream().map(Conflict::id).filter(id -> !choices.containsKey(id)).toList();
    if (!missing.isEmpty()) {
      return new MissingChoice(missing);
    }
    if (assembly.isEmpty()) {
      return new WholeFile(choices.get(0));
    }
    return known.<Resolution>map(Resolved::new).orElseGet(() -> assembly.get().assemble(choices));
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "EntryMerge[conflicts="
        + conflicts.size()
        + ", mergedByThemselves="
        + mergedByThemselves
        + ", wholeFileOnly="
        + wholeFileOnly()
        + "]";
  }
}
