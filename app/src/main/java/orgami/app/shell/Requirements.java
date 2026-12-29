package orgami.app.shell;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.scene.Node;
import orgami.app.controls.RequirementsSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.InspectorModel;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.PropertyInput;
import orgami.app.session.SessionState;
import orgami.app.write.Change;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetStateWithProperties;
import orgami.engine.preferences.TypedProperty;
import orgami.store.Preview;
import orgami.store.WriteResult;

/**
 * Asks for the properties that a state wants ({@code requires} in plan/CONFIG.md §3) before an
 * entry gets it. Every change of the interface passes here; one that needs nothing goes on as it
 * is, at once. The values are asked for before what the change itself asks, such as a note, and are
 * written with it. What a file has is never looked at otherwise. Used on the JavaFX Application
 * Thread.
 */
final class Requirements {
  /** Shows a sheet, which closes with its answer. */
  @FunctionalInterface
  interface Sheets {
    void open(
        Consumer<Optional<Map<String, String>>> answer,
        Function<Consumer<Optional<Map<String, String>>>, Node> maker);
  }

  private final Messages messages;
  private final Writer writer;
  private final Supplier<SessionState> state;
  private final Sheets sheets;

  /** The values of changes that were not made, by the key of their property: they are kept. */
  private final Map<String, String> kept = new HashMap<>();

  /** What they are for. */
  private record Subject(Object entry, String word) {
    static Subject of(EntryInfo entry, String word) {
      return new Subject(known(entry), word);
    }

    /** What an entry is known by, once its file was read again. */
    static Object known(EntryInfo entry) {
      return List.of(entry.file().path(), entry.outlinePath(), entry.title());
    }

    boolean isIn(Concern concern) {
      return concern.entries().stream().anyMatch(one -> entry.equals(known(one.entry().info())));
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Subject[]";
    }
  }

  private Optional<Subject> keptFor = Optional.empty();

  Requirements(Messages messages, Writer writer, Supplier<SessionState> state, Sheets sheets) {
    this.messages = messages;
    this.writer = writer;
    this.state = state;
    this.sheets = sheets;
  }

  /**
   * Completes changes with what the user is asked for, one entry after the other.
   *
   * @param next receives the changes to make, and how many the user gave up
   */
  void complete(List<Change> changes, BiConsumer<List<Change>, Integer> next) {
    complete(new ArrayDeque<>(changes), new ArrayList<>(), changes.size(), next);
  }

  private void complete(
      Deque<Change> left, List<Change> ready, int all, BiConsumer<List<Change>, Integer> next) {
    while (!left.isEmpty()) {
      Change change = left.poll();
      Optional<String> wanted = change.newState();
      List<Property> missing =
          canBeMade(change.entry())
              ? wanted.map(word -> missing(change.entry().info(), word)).orElse(List.of())
              : List.of();
      if (!missing.isEmpty()) {
        ask(
            change,
            wanted.orElseThrow(),
            missing,
            values -> {
              values.ifPresent(given -> ready.add(change.with(given)));
              complete(left, ready, all, next);
            });
        return;
      }
      ready.add(change);
    }
    next.accept(ready, all - ready.size());
  }

  /**
   * Forgets the values that were given once they are written. Those of another entry stay: they are
   * also those that its refusal, still in sight, would write.
   *
   * @param concern what the change was for
   */
  void told(Outcome outcome, Concern concern) {
    if (outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Written
        && finished.operation().equals(SetStateWithProperties.NAME)
        && keptFor.filter(subject -> subject.isIn(concern)).isPresent()) {
      kept.clear();
      keptFor = Optional.empty();
    }
  }

  /** What is refused anyway, with the reason, needs no value. */
  private boolean canBeMade(SelectedEntry entry) {
    SessionState now = state.get();
    return !now.hasInvalidPreferences()
        && Optional.ofNullable(now.content().files().get(entry.path()))
            .filter(file -> !file.readOnlyReasons().isEmpty())
            .isEmpty();
  }

  /** Returns the properties that a state wants and an entry lacks, in the order of the wish. */
  static List<Property> missing(EntryInfo entry, String word) {
    if (entry.keyword().filter(word::equals).isPresent()) {
      return List.of();
    }
    return entry.file().settings().keywords().settings(word).requires().stream()
        .filter(SetProperty::isSettable)
        // What orgami must not write cannot be asked for here.
        .filter(
            key -> entry.file().settings().property(key).filter(TypedProperty::readOnly).isEmpty())
        .filter(key -> entry.property(key).filter(value -> !value.text().isBlank()).isEmpty())
        .map(key -> InspectorModel.property(entry, key))
        .toList();
  }

  private void ask(
      Change change,
      String word,
      List<Property> missing,
      Consumer<Optional<Map<String, String>>> answer) {
    EntryInfo entry = change.entry().info();
    Subject subject = Subject.of(entry, word);
    PropertyInput input = new PropertyInput(messages, state.get().today());
    List<Property> asked =
        missing.stream()
            .map(one ->
                keptFor.filter(subject::equals).isPresent() && kept.containsKey(one.key())
                    ? one.with(kept.get(one.key()))
                    : one)
            .toList();
    sheets.open(
        values -> {
          values.ifPresent(given -> {
            kept.clear();
            kept.putAll(given);
            keptFor = Optional.of(subject);
          });
          answer.accept(values);
        },
        given -> {
          RequirementsSheet sheet =
              new RequirementsSheet(messages, input, word, entry.title(), asked, given);
          sheet.setOnChanged(values -> rehearse(sheet, change, values));
          rehearse(sheet, change, sheet.values());
          return sheet;
        });
  }

  private void rehearse(RequirementsSheet sheet, Change change, Map<String, String> values) {
    writer.rehearse(
        change.with(values),
        (outcome, asksMore) -> {
          if (!values.equals(sheet.values())) {
            // Another rehearsal is on its way.
            return;
          }
          if (outcome instanceof Outcome.Rehearsed(_, _, Preview.Change(var diff, _, _))) {
            sheet.showLines(diff, asksMore);
          } else {
            sheet.showNoLines(messages.text("requires.no-lines"));
          }
        });
  }
}
