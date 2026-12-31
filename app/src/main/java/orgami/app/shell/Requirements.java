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
import orgami.app.write.CaptureForm;
import orgami.app.write.Change;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetStateWithProperties;
import orgami.engine.preferences.TypedProperty;
import orgami.orgcore.edit.LineDiff;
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

  /**
   * @param changes those of the sheet with the values, as they were last shown
   */
  private record Values(Map<String, String> byKey, List<Change> changes) implements Reply {
    /** Describes the size only. */
    @Override
    public String toString() {
      return "Values[" + byKey.size() + "]";
    }
  }

  private record GivenUp() implements Reply {}

  /** The other button: a sheet for each entry, or not this one. */
  private record Other() implements Reply {}

  /**
   * The changes of a command, once the user was asked for everything.
   *
   * @param changes in their order; empty for those that the user leaves out
   * @param moved whether the files or the preferences changed while the user was asked: what is
   *     known of the changes, such as their questions, may be so no more
   */
  record Completed(List<Optional<Change>> changes, boolean moved) {}

  /** The changes that one sheet can be for, by their place among all. */
  private record Group(String word, List<Property> missing, List<Integer> places) {}

  private final Messages messages;
  private final Writer writer;
  private final Supplier<SessionState> state;
  private final Function<List<SelectedEntry>, String> titles;
  private final Sheets sheets;

  /** The sheet that is open. */
  private Optional<Asking> asking = Optional.empty();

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
                reply instanceof Values(_, List<Change> made)
                    ? Optional.of(made.getFirst())
                    : Optional.empty()));
  }

  /**
   * Has the sheet that is open show what would be written now. It stays as it is if that is the
   * same.
   */
  void follow(SessionState now) {
    asking.ifPresent(open -> open.follow(now));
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
   * @param next receives the changes, or nothing if the user gives up, which is for all of them
   */
  void completeEach(List<Change> changes, boolean again, Consumer<Optional<Completed>> next) {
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
    SessionState before = state.get();
    ask(
        new ArrayDeque<>(groups.values()),
        changes,
        ready,
        all ->
            next.accept(
                all.map(completed -> {
                  SessionState now = state.get();
                  boolean moved =
                      now.content() != before.content()
                          || !now.preferences().equals(before.preferences());
                  return new Completed(
                      moved
                          ? completed.stream()
                              .map(one -> one.map(change -> followed(change, now)))
                              .toList()
                          : completed,
                      moved);
                })));
  }

  /** Returns a change of the entry as the files have it now, if they have it. */
  private static Change followed(Change change, SessionState now) {
    return CaptureForm.follow(change.entry(), now.content()).map(change::of).orElse(change);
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
            case Values(_, List<Change> made) -> {
              for (int i = 0; i < made.size(); i++) {
                ready.set(group.places().get(i), Optional.of(made.get(i)));
              }
            }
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
          asking = Optional.empty();
          if (reply instanceof Values(Map<String, String> given, _)) {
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
                  values ->
                      given.accept(
                          values
                              .<Reply>map(typed -> new Values(typed, made(typed)))
                              .orElseGet(GivenUp::new)));
          other.ifPresent(name -> sheet.setOther(name, () -> given.accept(new Other())));
          if (changes.size() > 1) {
            sheet.setExample(titles.apply(List.of(first.entry())));
          }
          Asking open = new Asking(sheet, changes, state.get());
          asking = Optional.of(open);
          sheet.setOnChanged(_ -> open.rehearse());
          open.rehearse();
          return sheet;
        });
  }

  /** Returns the changes of the open sheet with the values. */
  private List<Change> made(Map<String, String> values) {
    return asking.map(open -> open.made(values)).orElse(List.of());
  }

  /** A sheet that is open, and what it shows. */
  private final class Asking {
    private final RequirementsSheet sheet;
    private List<Change> changes;
    private SessionState seen;

    /** Counts the rehearsals: only the last one counts. */
    private int rehearsals;

    /** What is shown; empty if there are no lines. */
    private Optional<Shown> shown = Optional.empty();

    /** That of the last lines: with other preferences than those nothing is written. */
    private Optional<Change.Basis> basis = Optional.empty();

    private record Shown(LineDiff diff, boolean asks) {
      /** Describes nothing of the content. */
      @Override
      public String toString() {
        return "Shown[]";
      }
    }

    Asking(RequirementsSheet sheet, List<Change> changes, SessionState seen) {
      this.sheet = sheet;
      this.changes = changes;
      this.seen = seen;
    }

    List<Change> made(Map<String, String> values) {
      return changes.stream().map(change -> change.with(values).on(basis)).toList();
    }

    void follow(SessionState now) {
      if (now.content() == seen.content()
          && now.preferences().equals(seen.preferences())
          && now.hasInvalidPreferences() == seen.hasInvalidPreferences()) {
        return;
      }
      seen = now;
      changes = changes.stream().map(change -> followed(change, now)).toList();
      rehearse();
    }

    void rehearse() {
      int mine = ++rehearsals;
      writer.rehearse(
          changes.getFirst().with(sheet.values()),
          rehearsal -> {
            if (mine == rehearsals) {
              show(rehearsal);
            }
          });
    }

    private void show(Change.Rehearsal rehearsal) {
      if (rehearsal.basis().isPresent()) {
        basis = rehearsal.basis();
      }
      if (rehearsal.outcome() instanceof Outcome.Rehearsed(_, _, Preview.Change(var diff, _, _))) {
        Optional<Shown> now = Optional.of(new Shown(diff, rehearsal.asks()));
        if (!now.equals(shown)) {
          sheet.showLines(diff, rehearsal.asks());
        }
        shown = now;
      } else {
        sheet.showNoLines(messages.text("requires.no-lines"));
        shown = Optional.empty();
      }
    }
  }
}
