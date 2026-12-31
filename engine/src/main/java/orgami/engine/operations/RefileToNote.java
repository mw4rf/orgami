package orgami.engine.operations;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.preferences.LogMode;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.tree.Document;
import orgami.store.EntryRef;

/**
 * Refiles entries to where {@code notes.daily.entry} adds an entry to the note of a day, one after
 * the other, each after what is there. It carries {@link Refile} and {@link RefileAdd}, has their
 * name, and writes the bytes that they write when each is made alone in this order: either all are
 * made, or none.
 *
 * <p>The place is found in the file as it is when it is written, as {@link CaptureEntry} finds it.
 * The headings of a day that are missing in a date tree are created first, as {@link CreateDay}
 * does.
 *
 * <p>An entry of another file is only added: {@link RefileRemove} is the second half. One of this
 * file is found before the first change and followed from there; it must be, with those it
 * contains, the text that the user saw. If one of them brings settings, such as {@code #+TODO:}, to
 * the file, nothing is made unless it is the last, as in {@link InTurn}.
 *
 * @param target one of those of the note of a day: the first level, the first heading, or a day of
 *     the date tree of the file
 * @param template what is written first, for a file that is being created
 * @param entries at least one, none of them in another one
 * @param log what is recorded in the entries, unless a {@code #+STARTUP:} line of the file says it
 * @param note for a record that wants one, the same for each
 */
public record RefileToNote(
    CaptureEntry.Target target,
    Optional<CreateFile> template,
    List<Moved> entries,
    LogMode log,
    NoteInput note)
    implements Operation {
  /**
   * An entry that comes to the note.
   *
   * @param here finds it if it is in the file of the note; empty if it comes from another one
   * @param text with the entries that it contains
   */
  public record Moved(Optional<EntryRef> here, MovedSubtree text) {
    public Moved {
      Objects.requireNonNull(here);
      Objects.requireNonNull(text);
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Moved[here=" + here.isPresent() + "]";
    }
  }

  private static final int NONE = -1;

  /**
   * @throws IllegalArgumentException if there is no entry, or if the note of a day has no such
   *     place
   */
  public RefileToNote {
    Objects.requireNonNull(template);
    Objects.requireNonNull(log);
    Objects.requireNonNull(note);
    entries = List.copyOf(entries);
    if (entries.isEmpty()) {
      throw new IllegalArgumentException("no entry");
    }
    boolean ofNote =
        switch (target) {
          case CaptureEntry.Target.TopLevel _, CaptureEntry.Target.UnderFirstHeading _ -> true;
          case CaptureEntry.Target.InDateTree tree -> tree.outline().isEmpty();
          case CaptureEntry.Target.UnderOutline _, CaptureEntry.Target.UnderSelected _ -> false;
        };
    if (!ofNote) {
      throw new IllegalArgumentException("not a place of the note of a day");
    }
  }

  @Override
  public String name() {
    return carried(entries.getFirst(), Optional.empty()).name();
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  private Operation carried(Moved moved, Optional<EntryRef> heading) {
    return moved.here().isPresent()
        ? new Refile(heading, RefilePlace.LAST, log, note)
        : new RefileAdd(moved.text(), heading.isPresent(), RefilePlace.LAST, log, note);
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    int[] places = new int[entries.size()];
    int[] starts = new int[entries.size()];
    for (int i = 0; i < places.length; i++) {
      places[i] = NONE;
      Optional<EntryRef> here = entries.get(i).here();
      if (here.isEmpty()) {
        continue;
      }
      switch (here.get().resolve(document)) {
        case EntryRef.Resolution.Found(int entry) -> places[i] = entry;
        case EntryRef.Resolution.Failure failure -> {
          return new Outcome.Refused(Refusal.of(failure), 0);
        }
      }
      starts[i] = document.allEntries().get(places[i]).span().start();
      if (!MovedSubtree.of(situation.file(), places[i]).equals(entries.get(i).text())) {
        return new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, starts[i]);
      }
    }

    PlanSequence sequence = new PlanSequence(situation);
    template.ifPresent(first -> add(sequence, first.plan(sequence.whole()), places, 0));
    if (target instanceof CaptureEntry.Target.InDateTree tree && !sequence.isRefused()) {
      add(sequence, new CreateDay(tree.day()).plan(sequence.whole()), places, 0);
    }
    SettingsReader reader = new SettingsReader(situation.preferences());
    Settings settings = reader.settings(sequence.document());
    for (int i = 0; i < places.length && !sequence.isRefused(); i++) {
      if (i > 0 && !reader.settings(sequence.document()).isSameAs(settings)) {
        return new Outcome.Refused(Refusal.ENTRIES_CHANGE_SETTINGS, starts[i - 1]);
      }
      if (entries.get(i).here().isPresent() && places[i] == NONE) {
        return new Outcome.Refused(Refusal.ENTRY_NOT_FOUND, starts[i]);
      }
      Optional<Integer> parent = Optional.empty();
      if (!(target instanceof CaptureEntry.Target.TopLevel)) {
        OptionalInt heading = heading(sequence.whole());
        if (heading.isEmpty()) {
          return new Outcome.Refused(Refusal.TARGET_NOT_FOUND, starts[i]);
        }
        parent = Optional.of(heading.getAsInt());
      }
      Operation operation =
          carried(
              entries.get(i), parent.map(entry -> EntryRef.capture(sequence.document(), entry)));
      int at = places[i] == NONE ? parent.orElse(NONE) : places[i];
      Outcome outcome = operation.plan(at == NONE ? sequence.whole() : sequence.at(at));
      if (outcome instanceof Outcome.NeedsInput) {
        return outcome;
      }
      add(sequence, outcome, places, starts[i]);
    }
    return sequence.build();
  }

  /** Adds a change, and follows the entries of this file through it. */
  private static void add(PlanSequence sequence, Outcome outcome, int[] places, int offset) {
    if (outcome instanceof Outcome.Planned(EditPlan plan)) {
      int[] after = InTurn.places(plan, sequence.document().allEntries().size());
      for (int i = 0; i < places.length; i++) {
        if (places[i] != NONE) {
          places[i] = after[places[i]];
        }
      }
    }
    sequence.add(outcome, offset);
  }

  private OptionalInt heading(Situation now) {
    return switch (target) {
      case CaptureEntry.Target.InDateTree tree -> CreateDay.find(now.file(), tree.day());
      default ->
          now.file().document().allEntries().isEmpty() ? OptionalInt.empty() : OptionalInt.of(0);
    };
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "RefileToNote[entries=" + entries.size() + "]";
  }
}
