package orgami.engine.operations;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import orgami.orgcore.tree.Document;
import orgami.store.EntryRef;

/**
 * Changes of several entries of one file, made one after the other and written as one: either all
 * of them are, or none. The bytes are those that the same operations write when each is made alone
 * in this order.
 *
 * <p>Every entry is found before the first change, so that no change can hide another entry or be
 * taken for it. No entry may contain another one. An operation that moves entries, other than
 * {@link Refile} and {@link ArchiveInFile}, may only move entries whose turn has come.
 *
 * @param steps at least one; all are of one kind, which gives this one its name
 */
public record InTurn(List<Step> steps) implements Operation {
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

  /**
   * @throws IllegalArgumentException if there is no change, or if they are of several kinds
   */
  public InTurn {
    steps = List.copyOf(steps);
    if (steps.stream().map(step -> step.operation().name()).distinct().count() != 1) {
      throw new IllegalArgumentException("not changes of one kind");
    }
  }

  @Override
  public String name() {
    return steps.getFirst().operation().name();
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
    for (int i = 0; i < entries.length; i++) {
      Step step = steps.get(i);
      entries[i] = NONE;
      if (step.entry().isPresent()) {
        switch (step.entry().get().resolve(document)) {
          case EntryRef.Resolution.Found(int entry) -> entries[i] = entry;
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

    PlanSequence sequence = new PlanSequence(situation);
    for (int i = 0; i < entries.length && !sequence.isRefused(); i++) {
      int turn = i;
      Situation now = entries[i] == NONE ? sequence.whole() : sequence.at(entries[i]);
      Consumer<EntryShift> moved =
          shift -> {
            for (int later = turn + 1; later < entries.length; later++) {
              entries[later] = shift.of(entries[later]);
              headings[later] = headings[later] == NONE ? NONE : shift.of(headings[later]);
            }
          };
      Outcome outcome =
          switch (steps.get(i).operation()) {
            case Refile refile -> at(refile, now, headings[i]).plan(now, moved);
            case ArchiveInFile archive -> archive.plan(now, moved);
            case Operation other -> other.plan(now);
          };
      if (outcome instanceof Outcome.NeedsInput) {
        return outcome;
      }
      sequence.add(outcome, starts[i]);
    }
    return sequence.build();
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
