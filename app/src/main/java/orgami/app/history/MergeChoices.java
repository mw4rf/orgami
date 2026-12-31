package orgami.app.history;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.app.history.MergeQuestions.Key;
import orgami.app.history.MergeQuestions.Note;
import orgami.app.history.MergeQuestions.Question;
import orgami.engine.history.EntryMerge;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.history.EntryMerge.Defect;
import orgami.engine.sync.ConflictedFile;
import orgami.engine.sync.FileResolution;

/**
 * What the user has chosen for the questions of a merge. In memory only, and nothing comes of it by
 * itself.
 *
 * <p>Invariant: there is a choice only for a question that is asked, which has the texts that the
 * user saw when choosing. A question that comes again in another rehearsal keeps its choice; one of
 * which anything is different has none.
 */
final class MergeChoices {
  private final Map<Key, Choice> chosen = new HashMap<>();

  /** The files whose entries could not be joined as chosen, by {@link Note#whole}. */
  private final Map<Key, Optional<Defect>> refused = new HashMap<>();

  /** Forgets the choices for what is not asked any more. */
  void keepFor(MergeQuestions questions) {
    Set<Key> asked = new HashSet<>();
    for (Note note : questions.notes()) {
      asked.add(note.whole());
      note.questions().forEach(question -> asked.add(question.key()));
    }
    chosen.keySet().retainAll(asked);
    refused.keySet().retainAll(asked);
  }

  /**
   * @throws IllegalArgumentException if it is not offered
   */
  void choose(Note note, Question question, Choice choice) {
    if (!question.choices().contains(choice)) {
      throw new IllegalArgumentException("not offered");
    }
    if (!question.key().equals(note.whole())) {
      chosen.remove(note.whole());
    }
    chosen.put(question.key(), choice);
  }

  /** Chooses a side for every question of a file. */
  void chooseAll(Note note, Choice side) {
    note.questions().forEach(question -> choose(note, question, side));
  }

  /** Takes the whole file of a side, whatever is chosen for its entries. */
  void chooseWhole(Note note, Choice side) {
    if (side == Choice.BOTH) {
      throw new IllegalArgumentException("not offered");
    }
    chosen.put(note.whole(), side);
  }

  Optional<Choice> of(Question question) {
    return Optional.ofNullable(chosen.get(question.key()));
  }

  /** The side of which the whole file is taken in place of a choice for each entry. */
  Optional<Choice> whole(Note note) {
    return Optional.ofNullable(chosen.get(note.whole()));
  }

  /** Remembers that the entries cannot be joined as chosen; empty if git was told, not why. */
  void refuse(Note note, Optional<Defect> why) {
    refused.put(note.whole(), why);
  }

  /** Whether the whole file is offered, since the entries could not be joined. */
  boolean isRefused(Note note) {
    return refused.containsKey(note.whole());
  }

  Optional<Defect> defect(Note note) {
    return refused.getOrDefault(note.whole(), Optional.empty());
  }

  /** Returns how many questions have no choice yet. */
  int missing(MergeQuestions questions) {
    int missing = 0;
    for (Note note : questions.notes()) {
      if (whole(note).isEmpty()) {
        for (Question question : note.questions()) {
          missing += of(question).isEmpty() ? 1 : 0;
        }
      }
    }
    return missing;
  }

  /** What the choices come to. */
  sealed interface Outcome {
    /** One for each file in conflict, by its path. */
    record Files(Map<String, FileResolution> resolutions) implements Outcome {}

    /** Files whose entries cannot be joined as chosen. */
    record Refused(Map<Note, Defect> notes) implements Outcome {}

    /** A choice is missing. */
    record Missing() implements Outcome {}
  }

  /** Makes what the merge is made of. For any thread that has this and nobody else. */
  Outcome outcome(MergeQuestions questions) {
    Map<String, FileResolution> all = new LinkedHashMap<>(questions.settled());
    Map<Note, Defect> defects = new LinkedHashMap<>();
    for (Note note : questions.notes()) {
      EntryMerge.Resolution end =
          whole(note)
              .<EntryMerge.Resolution>map(EntryMerge.WholeFile::new)
              .orElseGet(() -> note.merge().resolve(byNumber(note.questions())));
      switch (end) {
        case EntryMerge.MissingChoice _ -> {
          return new Outcome.Missing();
        }
        case EntryMerge.ContentRefused(Defect why) -> defects.put(note, why);
        case EntryMerge.Resolved _, EntryMerge.WholeFile _ ->
            all.put(note.file().path(), ConflictedFile.resolution(end).orElseThrow());
      }
    }
    return defects.isEmpty() ? new Outcome.Files(all) : new Outcome.Refused(defects);
  }

  private Map<Integer, Choice> byNumber(List<Question> questions) {
    Map<Integer, Choice> choices = new HashMap<>();
    for (Question question : questions) {
      of(question).ifPresent(choice -> choices.put(question.id(), choice));
    }
    return choices;
  }

  /** The same choices, for another thread. */
  MergeChoices copy() {
    MergeChoices copy = new MergeChoices();
    copy.chosen.putAll(chosen);
    copy.refused.putAll(refused);
    return copy;
  }
}
