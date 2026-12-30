package orgami.engine.operations;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.store.EntryRef;

/**
 * Changes of several entries of one file, made one after the other and written as one: either all
 * of them are, or none. The bytes are those that the same operations write when each is made alone
 * in this order.
 *
 * <p>Every entry is found before the first change, and followed from there: each plan says which
 * entry of the text before it each entry of its result is. An entry that a change takes away or
 * rewrites before its turn is refused, and so is one that has two turns, or that contains another
 * one if one of the two changes reaches beyond its own entry: its turn would then be about
 * something else than what was found. The order is free. But a change may rewrite the statistics
 * cookie in the titles above it: those above have their turn first. An entry that a change before
 * its turn has made look like another one is refused, as it is when it is changed alone.
 *
 * <p>All of them are made with the settings that the file has at the start. If one adds or takes
 * away a line that changes these, such as {@code #+TODO:}, none is made, unless it is the last.
 * What is not in {@link orgami.engine.settings.Settings} is read by each in the text it changes.
 *
 * @param kind the name of one of the steps, which is that of all of them together
 * @param steps at least one
 */
public record InTurn(String kind, List<Step> steps) implements Operation {
  /**
   * @param entry captured when the user acted; empty for an operation on the file
   */
  public record Step(Optional<EntryRef> entry, Operation operation) {
    public Step {
      Objects.requireNonNull(entry);
      Objects.requireNonNull(operation);
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Step[" + operation.name() + "]";
    }
  }

  private static final int NONE = -1;
  private static final Pattern BLANK_END = Pattern.compile("(?:\\r?\\n[ \\t]*+)++\\z");

  /**
   * @throws IllegalArgumentException if no step has the name
   */
  public InTurn {
    steps = List.copyOf(steps);
    if (steps.stream().noneMatch(step -> step.operation().name().equals(kind))) {
      throw new IllegalArgumentException("not the name of a change");
    }
  }

  /**
   * Changes of one kind, which gives this one its name.
   *
   * @throws IllegalArgumentException if there is no change, or if they are of several kinds
   */
  public InTurn(List<Step> steps) {
    this(nameOf(steps), steps);
  }

  private static String nameOf(List<Step> steps) {
    List<String> names = steps.stream().map(step -> step.operation().name()).distinct().toList();
    if (names.size() != 1) {
      throw new IllegalArgumentException("not changes of one kind");
    }
    return names.getFirst();
  }

  @Override
  public String name() {
    return kind;
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public boolean writesArchives() {
    return steps.stream().anyMatch(step -> step.operation().writesArchives());
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    Map<EntryRef, Integer> found = new HashMap<>();
    int[] entries = new int[steps.size()];
    int[] headings = new int[steps.size()];
    int[] starts = new int[steps.size()];
    String[] texts = new String[steps.size()];
    for (int i = 0; i < entries.length; i++) {
      Step step = steps.get(i);
      entries[i] = NONE;
      if (step.entry().isPresent()) {
        switch (step.entry().get().resolve(document)) {
          case EntryRef.Resolution.Found(int entry) -> {
            entries[i] = entry;
            texts[i] = ownText(document, entry);
          }
          case EntryRef.Resolution.Failure failure -> {
            return new Outcome.Refused(Refusal.of(failure), 0);
          }
        }
      }
      starts[i] = entries[i] == NONE ? 0 : document.allEntries().get(entries[i]).span().start();
      headings[i] = NONE;
      if (step.operation() instanceof Refile refile && refile.heading().isPresent()) {
        headings[i] =
            found.computeIfAbsent(
                refile.heading().get(),
                heading ->
                    heading.resolve(document) instanceof EntryRef.Resolution.Found(int entry)
                        ? entry
                        : NONE);
        if (headings[i] == NONE) {
          return new Outcome.Refused(Refusal.DESTINATION_NOT_FOUND, starts[i]);
        }
      }
    }

    for (int i = 0; i < entries.length; i++) {
      if (isMetBefore(document, entries, i)) {
        return new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, starts[i]);
      }
    }

    SettingsReader settings = new SettingsReader(situation.preferences());
    PlanSequence sequence = new PlanSequence(situation);
    for (int i = 0; i < entries.length && !sequence.isRefused(); i++) {
      Operation operation = steps.get(i).operation();
      if (entries[i] != NONE && !ownText(sequence.document(), entries[i]).equals(texts[i])) {
        return new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, starts[i]);
      }
      Situation now = entries[i] == NONE ? sequence.whole() : sequence.at(entries[i]);
      Outcome outcome =
          (operation instanceof Refile refile ? at(refile, now, headings[i]) : operation).plan(now);
      if (outcome instanceof Outcome.NeedsInput) {
        return outcome;
      }
      if (outcome instanceof Outcome.Planned(EditPlan plan)) {
        if (entries[i] != NONE && isLikeAnother(sequence.document(), entries[i])) {
          return new Outcome.Refused(Refusal.ENTRY_AMBIGUOUS_PATH, starts[i]);
        }
        int[] places = places(plan, sequence.document().allEntries().size());
        for (int later = i + 1; later < entries.length; later++) {
          if (entries[later] != NONE) {
            entries[later] = places[entries[later]];
            if (entries[later] == NONE) {
              return new Outcome.Refused(Refusal.ENTRY_NOT_FOUND, starts[later]);
            }
          }
          if (headings[later] != NONE) {
            headings[later] = places[headings[later]];
            if (headings[later] == NONE) {
              return new Outcome.Refused(Refusal.DESTINATION_NOT_FOUND, starts[later]);
            }
          }
        }
      }
      sequence.add(outcome, starts[i]);
      if (outcome instanceof Outcome.Planned
          && i < entries.length - 1
          && !settings.settings(sequence.document()).isSameAs(situation.file().settings())) {
        return new Outcome.Refused(Refusal.ENTRIES_CHANGE_SETTINGS, starts[i]);
      }
    }
    return sequence.build();
  }

  /**
   * Whether an entry is that of an earlier step, or if one of the two contains the other and one of
   * the changes may reach it from there.
   */
  private boolean isMetBefore(Document document, int[] entries, int step) {
    int entry = entries[step];
    if (entry == NONE) {
      return false;
    }
    List<Entry> all = document.allEntries();
    for (int i = 0; i < step; i++) {
      int other = entries[i];
      if (other == entry) {
        // Several entries go to one heading.
        if (!(steps.get(step).operation() instanceof RefileAdd)) {
          return true;
        }
      } else if (other != NONE
          && !(isWithinEntry(steps.get(step)) && isWithinEntry(steps.get(i)))
          && Math.max(entry, other) < OutlinePaths.subtreeEnd(all, Math.min(entry, other))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a change of the entry alone would be refused because another one has its path. The
   * changes before may have made it so.
   */
  private static boolean isLikeAnother(Document document, int entry) {
    return !(EntryRef.capture(document, entry).resolve(document)
        instanceof EntryRef.Resolution.Found);
  }

  private static boolean isWithinEntry(Step step) {
    return step.operation().reach() == Reach.ENTRY;
  }

  /** Returns where a change leaves each entry; {@link #NONE} if it takes it away. */
  private static int[] places(EditPlan plan, int entryCount) {
    int[] places = new int[entryCount];
    Arrays.fill(places, NONE);
    List<StructuralDelta.Slot> slots = plan.expectedDelta().slots(entryCount);
    for (int place = 0; place < slots.size(); place++) {
      OptionalInt origin = slots.get(place).origin();
      if (origin.isPresent()) {
        places[origin.getAsInt()] = place;
      }
    }
    return places;
  }

  /**
   * Returns the text of an entry without its last blank lines, which archiving next to it changes,
   * and without the last newline, which a file may lack until something is added.
   */
  private static String ownText(Document document, int entry) {
    String text = document.source().text(document.allEntries().get(entry).ownSpan());
    return BLANK_END.matcher(text).replaceFirst("");
  }

  /** The change before may have given the heading another place among its namesakes. */
  private static Refile at(Refile refile, Situation now, int heading) {
    return heading == NONE
        ? refile
        : new Refile(
            Optional.of(EntryRef.capture(now.file().document(), heading)),
            refile.place(),
            refile.log(),
            refile.note());
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "InTurn[" + name() + ", steps=" + steps.size() + "]";
  }
}
