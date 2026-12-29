package orgami.engine.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.preferences.TodoPreferences.Keyword;
import orgami.engine.preferences.TodoPreferences.SequenceType;

/**
 * The task keywords in force in one file. Immutable.
 *
 * <p>Org sees the sequences of a file as one list, in which a keyword may be repeated. A keyword is
 * done if any sequence has it among its done ones; if no sequence has any, the last keyword of the
 * list is done (oracle {@code agenda/todo-*.org}).
 */
public final class TodoKeywords {
  private final List<KeywordSequence> sequences;
  private final Map<String, Keyword> keywords;
  private final List<String> words;
  private final List<String> active;
  private final List<String> done;
  private final Set<String> doneWords;

  TodoKeywords(List<KeywordSequence> sequences, Map<String, Keyword> keywords) {
    this.sequences = sequences.stream().filter(sequence -> !sequence.words().isEmpty()).toList();
    this.keywords = Collections.unmodifiableMap(new LinkedHashMap<>(keywords));
    this.words = this.sequences.stream().flatMap(sequence -> sequence.words().stream()).toList();
    List<String> declared =
        this.sequences.stream().flatMap(sequence -> sequence.done().stream()).toList();
    this.done = declared.isEmpty() && !words.isEmpty() ? List.of(words.getLast()) : declared;
    this.doneWords = Set.copyOf(new HashSet<>(done));
    this.active = words.stream().filter(word -> !doneWords.contains(word)).toList();
  }

  /** Returns the sequences in the order in which Org considers them, without the empty ones. */
  public List<KeywordSequence> sequences() {
    return sequences;
  }

  /** Returns every keyword, sequence after sequence; one of two sequences is there twice. */
  public List<String> words() {
    return words;
  }

  /** Returns the keywords of open tasks, in order, repeated if several sequences have them. */
  public List<String> active() {
    return active;
  }

  /** Returns the keywords of finished tasks, in order, repeated if several sequences have them. */
  public List<String> done() {
    return done;
  }

  public boolean contains(String word) {
    return words.contains(word);
  }

  public boolean isDone(String word) {
    return doneWords.contains(word);
  }

  /** Returns the settings of a keyword; Org's defaults when it has none. */
  public Keyword settings(String word) {
    return keywords.getOrDefault(word, Keyword.DEFAULTS);
  }

  /**
   * Returns the state that the command {@code org-todo} gives to an entry; nothing when it removes
   * the keyword.
   *
   * <p>In a sequence it is the next keyword of the whole list, but nothing after the last done one
   * of the sequence. In a set of types it is the first done keyword of the set. An entry without
   * keyword gets the first of all; Emacs may instead return to the sequence that the entry was in
   * before, which orgami does not remember.
   *
   * <p>Verify: read in the source of Org 9.8.7, without an oracle case yet. Emacs asks for the
   * state instead of taking the next one when some keyword has a selection key.
   */
  public Optional<String> next(Optional<String> current) {
    int at = current.map(words::indexOf).orElse(-1);
    if (at < 0) {
      return words.stream().findFirst();
    }
    KeywordSequence sequence = sequenceOf(words.get(at));
    boolean lastDone =
        !sequence.done().isEmpty() && sequence.done().getLast().equals(words.get(at));
    if (lastDone || at == words.size() - 1) {
      return Optional.empty();
    }
    return Optional.of(
        sequence.type() == SequenceType.TYPE ? firstDone(sequence) : words.get(at + 1));
  }

  /**
   * Returns the state after this one in the whole list, whatever the sequences, as {@code
   * org-shiftright} does: no keyword comes after the last one and before the first one.
   *
   * <p>Verify: as {@link #next}.
   */
  public Optional<String> following(Optional<String> current) {
    return neighbour(current, 1);
  }

  /** The reverse of {@link #following}, as {@code org-shiftleft}. */
  public Optional<String> preceding(Optional<String> current) {
    return neighbour(current, -1);
  }

  /** Returns the keyword that finishes a task: the first done one of its sequence. */
  public Optional<String> finished(Optional<String> current) {
    return current
        .filter(words::contains)
        .map(word -> firstDone(sequenceOf(word)))
        .or(() -> done.stream().findFirst());
  }

  private Optional<String> neighbour(Optional<String> current, int step) {
    // The place 0 is that of an entry without keyword.
    int places = words.size() + 1;
    int place = current.map(words::indexOf).orElse(-1) + 1;
    int found = Math.floorMod(place + step, places);
    return found == 0 ? Optional.empty() : Optional.of(words.get(found - 1));
  }

  private String firstDone(KeywordSequence sequence) {
    return sequence.done().isEmpty() ? done.getFirst() : sequence.done().getFirst();
  }

  /**
   * Org names a sequence by its first keyword, so of two sequences with the same first keyword it
   * finds the first one.
   */
  private KeywordSequence sequenceOf(String word) {
    return firstWith(firstWith(word).words().getFirst());
  }

  private KeywordSequence firstWith(String word) {
    return sequences.stream()
        .filter(sequence -> sequence.words().contains(word))
        .findFirst()
        .orElseThrow();
  }

  /** Whether these are the same sequences with the same settings, as other lines may declare. */
  boolean isSameAs(TodoKeywords other) {
    return sequences.equals(other.sequences) && keywords.equals(other.keywords);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "TodoKeywords[sequences=" + sequences.size() + ", words=" + words.size() + "]";
  }

  /** Reads the values of keyword lines. */
  static final class Lines {
    private final List<KeywordSequence> sequences = new ArrayList<>();
    private final Map<String, Keyword> keywords = new LinkedHashMap<>();
    private final Map<String, Keyword> preferences;

    /**
     * @param preferences what the preferences say of keywords: their colour and the properties they
     *     require are not in the lines
     */
    Lines(Map<String, Keyword> preferences) {
      this.preferences = preferences;
    }

    void add(SequenceType type, String value) {
      List<String> words = Words.of(value);
      int bar = words.indexOf("|");
      List<String> all = new ArrayList<>();
      int before = 0;
      for (int i = 0; i < words.size(); i++) {
        if (words.get(i).equals("|")) {
          continue;
        }
        KeywordSpelling spelling = KeywordSpelling.read(words.get(i));
        if (spelling.word().isEmpty()) {
          continue;
        }
        all.add(spelling.word());
        before += i < bar ? 1 : 0;
        Keyword known = preferences.getOrDefault(spelling.word(), Keyword.DEFAULTS);
        keywords.put(
            spelling.word(),
            new Keyword(
                spelling.key(),
                known.color(),
                spelling.logEnter(),
                spelling.logLeave(),
                known.requires()));
      }
      int active = bar >= 0 ? before : Math.max(0, all.size() - 1);
      sequences.add(
          new KeywordSequence(type, all.subList(0, active), all.subList(active, all.size())));
    }

    TodoKeywords read() {
      return new TodoKeywords(sequences, keywords);
    }
  }
}
