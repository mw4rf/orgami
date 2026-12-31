package orgami.engine.operations;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import orgami.engine.history.EntryPairs;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Brings an entry back as it was in a version of the file, with those it contained (plan/SAFETY.md
 * §8). No command of Org does this: the text is that of the version, and the rest of the file stays
 * as it is, statistics cookies included.
 *
 * <p>If the file still has the entry, as {@link EntryPairs} knows it, the version takes its place,
 * with its level there. If it is gone, it comes back where it stood: under the same parent, after
 * the nearest of the entries before it that is still there, or as the first one if none is. Without
 * its parent it goes to the end of the first level.
 *
 * <p>Lines get the line ending of the file, and a missing final newline is added. If the level is
 * another one than in the version, the headlines and what is indented with them change as when Org
 * moves the entry; else every character of a line is as it was.
 *
 * @param version the file as it was
 * @param entry the entry of the version, by its place in {@code Document.allEntries}
 * @param compared the file as the user has compared it with the version. If it has another text by
 *     then, nothing is written: another entry might be replaced, or text that the user has not
 *     seen.
 */
public record RestoreEntry(Document version, int entry, Document compared) implements Operation {
  /**
   * @throws IllegalArgumentException if the version has no such entry
   */
  public RestoreEntry {
    Objects.requireNonNull(compared);
    int count = version.allEntries().size();
    if (entry < 0 || entry >= count) {
      throw new IllegalArgumentException("no entry " + entry + " of " + count);
    }
  }

  /**
   * Where the entry goes.
   *
   * @param first the first entry that it replaces, or the one that it comes before
   * @param end the place after the last one that it replaces; {@code first} if it replaces none
   */
  private record Place(int first, int end, int level) {
    boolean replaces() {
      return first < end;
    }
  }

  /**
   * The text to write and its structure.
   *
   * @param refused why there is no text
   */
  private record Text(List<String> lines, List<EntryOutline> outlines, Optional<Refusal> refused) {
    static Text refused(Refusal reason) {
      return new Text(List.of(), List.of(), Optional.of(reason));
    }
  }

  @Override
  public String name() {
    return "restore-entry";
  }

  /** The entry may not be there: there is none to designate. */
  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  /**
   * Returns the identifiers that would come back with the entry and that the file did not have when
   * it was compared. The operation looks at one file: whoever knows the others can look there.
   */
  public Set<String> identifiers() {
    Set<String> back = new HashSet<>();
    for (int i = entry; i < end(version, entry); i++) {
      back.addAll(identifiers(version, i));
    }
    back.removeAll(Identifiers.in(compared));
    return Set.copyOf(back);
  }

  @Override
  public Outcome plan(Situation situation) {
    Document now = situation.file().document();
    if (!now.source().equals(compared.source())) {
      return new Outcome.Refused(Refusal.CHANGED_SINCE_COMPARISON, 0);
    }
    Place place = place(now);
    int offset =
        place.first() < now.allEntries().size()
            ? SubtreeRemoval.span(now, place.first()).start()
            : now.source().length();

    List<String> lines = lines(version, entry);
    if (now.source().lineEndings().style() != LineEndings.Style.MIXED
        && lines.stream().anyMatch(line -> line.indexOf('\r') >= 0)) {
      return new Outcome.Refused(Refusal.CARRIAGE_RETURN, offset);
    }
    Text text = text(lines, place.level(), situation);
    if (text.refused().isPresent()) {
      return new Outcome.Refused(text.refused().get(), offset);
    }
    if (place.replaces() && text.lines().equals(lines(now, place.first()))) {
      return new Outcome.NoChange();
    }
    if (repeatsIdentifier(now, place)) {
      return new Outcome.Refused(Refusal.ID_ALREADY_USED, offset);
    }

    PlanBuilder plan = new PlanBuilder(now);
    boolean afterMark =
        place.first() < now.allEntries().size()
            && offset != now.allEntries().get(place.first()).span().start();
    if (place.replaces() || afterMark) {
      // A byte order mark stays first, although it is in the entry that the text comes before.
      plan.insertLines(place.first(), offset, text.lines());
      for (EntryOutline outline : text.outlines()) {
        plan.entries(new EntryChange.Added(place.first(), outline));
      }
      SubtreeRemoval.remove(plan, place.first(), place.end());
    } else {
      plan.addEntries(place.first(), text.lines(), text.outlines());
    }
    return plan.build();
  }

  private Place place(Document now) {
    EntryPairs pairs = EntryPairs.between(version, now);
    List<Entry> entries = now.allEntries();
    OptionalInt same = pairs.laterOf(entry);
    if (same.isPresent()) {
      int first = same.getAsInt();
      return new Place(first, end(now, first), entries.get(first).level());
    }
    int oldParent = pairs.earlierParent(entry);
    OptionalInt parent = pairs.laterOf(oldParent);
    if (parent.isEmpty()) {
      return new Place(entries.size(), entries.size(), 1);
    }
    int under = parent.getAsInt();
    int level = version.allEntries().get(entry).level();
    if (under != EntryPairs.TOP) {
      level += entries.get(under).level() - version.allEntries().get(oldParent).level();
    }
    int at = under + 1;
    OptionalInt neighbour =
        IntStream.iterate(entry - 1, i -> i > oldParent, i -> i - 1)
            .filter(i -> pairs.earlierParent(i) == oldParent)
            .map(i -> pairs.laterOf(i).orElse(EntryPairs.TOP))
            .filter(i -> i != EntryPairs.TOP && pairs.laterParent(i) == under)
            .findFirst();
    if (neighbour.isPresent()) {
      at = end(now, neighbour.getAsInt());
      // With more stars than its neighbour it would be a part of it.
      level = Math.min(level, entries.get(neighbour.getAsInt()).level());
    }
    // And those after it with more stars than it would be parts of it.
    while (at < entries.size() && entries.get(at).level() > level) {
      at++;
    }
    return new Place(at, at, level);
  }

  /** Returns the place after the last entry that an entry contains. */
  private static int end(Document document, int entry) {
    List<Entry> entries = document.allEntries();
    int end = entry + 1;
    while (end < entries.size() && entries.get(end).level() > entries.get(entry).level()) {
      end++;
    }
    return end;
  }

  /**
   * Returns the lines of an entry and of those it contains, without their endings. With mixed ones,
   * the carriage return is a character of its line.
   */
  private static List<String> lines(Document document, int entry) {
    SourceText source = document.source();
    String text = source.text(SubtreeRemoval.span(document, entry));
    if (source.lineEndings().style() == LineEndings.Style.CRLF) {
      text = text.replace("\r\n", "\n");
    }
    if (text.endsWith("\n")) {
      text = text.substring(0, text.length() - 1);
    }
    return List.of(text.split("\n", -1));
  }

  /** Returns the text at its new level, with the structure that it has for the settings of now. */
  private static Text text(List<String> lines, int level, Situation situation) {
    SyntaxSettings syntax = situation.file().settings().syntax();
    Document alone = read(lines, syntax);
    List<EntryOutline> outlines = DocumentOutline.of(alone).entries();
    int difference = level - alone.allEntries().getFirst().level();
    if (difference == 0) {
      return new Text(lines, outlines, Optional.empty());
    }
    PlanBuilder shift = new PlanBuilder(alone);
    LevelShift levels = new LevelShift(shift, syntax, situation.preferences());
    for (int i = 0; i < outlines.size(); i++) {
      levels.by(i, difference);
    }
    List<EntryOutline> shifted =
        IntStream.range(0, outlines.size()).mapToObj(shift::outline).toList();
    return switch (shift.build()) {
      case Outcome.Planned(EditPlan plan) -> {
        String text = plan.apply(alone.source()).text().text();
        List<String> moved = List.of(text.substring(1, text.length() - 1).split("\n", -1));
        yield DocumentOutline.of(read(moved, syntax)).entries().equals(shifted)
            ? new Text(moved, shifted, Optional.empty())
            : Text.refused(Refusal.HEADLINE_READ_DIFFERENTLY);
      }
      case Outcome.Refused(Refusal reason, int _) -> Text.refused(reason);
      case Outcome.NoChange _, Outcome.NeedsInput _ ->
          throw new IllegalStateException("another level without a change");
    };
  }

  /** The empty line keeps the carriage returns of a file with mixed line endings what they are. */
  private static Document read(List<String> lines, SyntaxSettings syntax) {
    return OrgParser.parse(SourceText.of("\n" + String.join("\n", lines) + "\n"), syntax);
  }

  private static Set<String> identifiers(Document document, int entry) {
    return new HashSet<>(
        Identifiers.of(document.allEntries().get(entry).propertyDrawer(), document.source()));
  }

  /** Whether an identifier would be there twice, in what comes back or beside it. */
  private boolean repeatsIdentifier(Document now, Place place) {
    Set<String> used = new HashSet<>(Identifiers.ofFile(now));
    for (int i = 0; i < now.allEntries().size(); i++) {
      if (i < place.first() || i >= place.end()) {
        used.addAll(identifiers(now, i));
      }
    }
    for (int i = entry; i < end(version, entry); i++) {
      for (String id : identifiers(version, i)) {
        if (!used.add(id)) {
          return true;
        }
      }
    }
    return false;
  }

  /** Describes the place only: the texts are the user's. */
  @Override
  public String toString() {
    return "RestoreEntry[entry=" + entry + "]";
  }
}
