package orgami.app.shell;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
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
    void open(Consumer<Reply> answer, Function<Consumer<Reply>, Node> maker);
  }

  /** What becomes of the entries of a sheet. */
  sealed interface Reply {}

  private record Values(Map<String, String> byKey) implements Reply {
    /** Describes the size only. */
    @Override
    public String toString() {
      return "Values[" + byKey.size() + "]";
    }
  }

  private record GivenUp() implements Reply {}

  /** The other button: a sheet for each entry, or not this one. */
  private record Other() implements Reply {}

  /** The changes that one sheet can be for, by their place among all. */
  private record Group(String word, List<Property> missing, List<Integer> places) {}

  private final Messages messages;
  private final Writer writer;
  private final Supplier<SessionState> state;
  private final Function<List<SelectedEntry>, String> titles;
  private final Sheets sheets;

  /**
   * The values of changes that were not made yet, by the key of their property: they are kept for
   * each entry until they are written.
   */
  private final Map<Subject, Map<String, String>> kept = new HashMap<>();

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

  /**
   * @param titles names some entries, one or more
   */
  Requirements(
      Messages messages,
      Writer writer,
      Supplier<SessionState> state,
      Function<List<SelectedEntry>, String> titles,
      Sheets sheets) {
    this.messages = messages;
    this.writer = writer;
    this.state = state;
    this.titles = titles;
    this.sheets = sheets;
  }

  /**
   * Completes a change of one entry with what the user is asked for.
   *
   * @param next receives the change to make, or nothing if the user gives it up
   */
  void complete(Change change, Consumer<Optional<Change>> next) {
    Optional<String> wanted = change.newState();
    List<Property> missing =
        canBeMade(change.entry())
            ? wanted.map(word -> missing(change.entry().info(), word)).orElse(List.of())
            : List.of();
    if (missing.isEmpty()) {
      next.accept(Optional.of(change));
      return;
    }
    ask(
        List.of(change),
        wanted.orElseThrow(),
        missing,
        Optional.empty(),
        reply ->
            next.accept(
                reply instanceof Values(Map<String, String> given)
                    ? Optional.of(change.with(given))
                    : Optional.empty()));
  }

  /**
   * Forgets the values that were given once they are written. Those of other entries stay: they are
   * also those that a refusal, still in sight, would write.
   *
   * @param concern what the change was for
   */
  void told(Outcome outcome, Concern concern) {
    if (outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Written
        && finished.operation().equals(SetStateWithProperties.NAME)) {
      kept.keySet().removeIf(subject -> subject.isIn(concern));
    }
  }

  /** Does the same for the entries that a command has changed. */
  void written(List<SelectedEntry> entries) {
    Set<Object> known =
        entries.stream().map(entry -> Subject.known(entry.info())).collect(Collectors.toSet());
    kept.keySet().removeIf(subject -> known.contains(subject.entry()));
  }

  // --- Several entries -------------------------------------------------------

  /**
   * Completes the changes of one command: those that lack the same values are asked for them once,
   * unless the user wants a sheet for each.
   *
   * @param again whether to take the values that were given before, without asking
   * @param next receives the changes in their order, without those that the user leaves out; or
   *     nothing if the user gives up, which is for all of them
   */
  void completeEach(
      List<Change> changes, boolean again, Consumer<Optional<List<Optional<Change>>>> next) {
    List<Optional<Change>> ready = new ArrayList<>(changes.stream().map(Optional::of).toList());
    Map<Object, Group> groups = new LinkedHashMap<>();
    for (int i = 0; i < changes.size(); i++) {
      Change change = changes.get(i);
      Optional<String> wanted = change.newState();
      List<Property> missing =
          wanted.map(word -> missing(change.entry().info(), word)).orElse(List.of());
      if (missing.isEmpty()) {
        continue;
      }
      String word = wanted.orElseThrow();
      Map<String, String> before =
          kept.getOrDefault(Subject.of(change.entry().info(), word), Map.of());
      if (again && missing.stream().allMatch(one -> before.containsKey(one.key()))) {
        ready.set(i, Optional.of(change.with(before)));
        continue;
      }
      // Two entries never have one identifier.
      Object alone =
          missing.stream().map(Property::key).anyMatch(Requirements::identifies) ? i : "";
      Object key =
          List.of(
              word,
              alone,
              missing.stream().map(one -> List.of(one.key(), one.definition())).toList());
      groups.computeIfAbsent(key, _ -> new Group(word, missing, new ArrayList<>())).places().add(i);
    }
    ask(new ArrayDeque<>(groups.values()), changes, ready, next);
  }

  private static boolean identifies(String key) {
    return key.equalsIgnoreCase("ID") || key.equalsIgnoreCase("CUSTOM_ID");
  }

  private void ask(
      Deque<Group> left,
      List<Change> changes,
      List<Optional<Change>> ready,
      Consumer<Optional<List<Optional<Change>>>> next) {
    if (left.isEmpty()) {
      next.accept(Optional.of(ready));
      return;
    }
    Group group = left.poll();
    List<Change> some = group.places().stream().map(changes::get).toList();
    Optional<String> other =
        some.size() > 1
            ? Optional.of(messages.text("requires.each"))
            : changes.size() > 1 ? Optional.of(messages.text("requires.leave")) : Optional.empty();
    ask(
        some,
        group.word(),
        group.missing(),
        other,
        reply -> {
          switch (reply) {
            case GivenUp _ -> {
              next.accept(Optional.empty());
              return;
            }
            case Values(Map<String, String> values) ->
                group
                    .places()
                    .forEach(
                        place -> ready.set(place, Optional.of(changes.get(place).with(values))));
            case Other _ when some.size() > 1 ->
                group
                    .places()
                    .reversed()
                    .forEach(place ->
                        left.push(new Group(group.word(), group.missing(), List.of(place))));
            case Other _ -> ready.set(group.places().getFirst(), Optional.empty());
          }
          ask(left, changes, ready, next);
        });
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

  /**
   * @param changes at least one; the values are for each of them
   * @param other the name of the other button
   */
  private void ask(
      List<Change> changes,
      String word,
      List<Property> missing,
      Optional<String> other,
      Consumer<Reply> answer) {
    Change first = changes.getFirst();
    List<Subject> subjects =
        changes.stream().map(change -> Subject.of(change.entry().info(), word)).toList();
    Map<String, String> before = kept.getOrDefault(subjects.getFirst(), Map.of());
    PropertyInput input = new PropertyInput(messages, state.get().today());
    List<Property> asked =
        missing.stream()
            .map(one -> before.containsKey(one.key()) ? one.with(before.get(one.key())) : one)
            .toList();
    sheets.open(
        reply -> {
          if (reply instanceof Values(Map<String, String> given)) {
            subjects.forEach(subject -> kept.put(subject, given));
          }
          answer.accept(reply);
        },
        given -> {
          RequirementsSheet sheet =
              new RequirementsSheet(
                  messages,
                  input,
                  word,
                  titles.apply(changes.stream().map(Change::entry).toList()),
                  asked,
                  values -> given.accept(values.<Reply>map(Values::new).orElseGet(GivenUp::new)));
          other.ifPresent(name -> sheet.setOther(name, () -> given.accept(new Other())));
          if (changes.size() > 1) {
            sheet.setExample(titles.apply(List.of(first.entry())));
          }
          sheet.setOnChanged(values -> rehearse(sheet, first, values));
          rehearse(sheet, first, sheet.values());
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
